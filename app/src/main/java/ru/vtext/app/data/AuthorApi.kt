package ru.vtext.app.data

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Справочник авторов через интернет: Wikidata и Википедия.
 *
 * Локальной базы нет. Поиск и карточки запрашиваются по сети, а открытые
 * карточки складываются в маленький кэш в `filesDir/author-cache`
 * (несколько килобайт на автора), чтобы повторный вход не дёргал сеть.
 */
class AuthorApi(private val context: Context) {

    data class AuthorHit(
        val qid: String,
        val name: String,
        val birth: Int?,
        val death: Int?,
        val citizenship: String,
        val occupations: String,
        val summary: String,
        val image: String,
        val ruwiki: String,
        val pd: String,
    )

    data class WorkHit(
        val qid: String,
        val author: String,
        val title: String,
        val year: Int?,
        val genre: String,
        val description: String,
        val authorName: String?,
        val ruwiki: String,
    )

    private val cacheDir = File(context.filesDir, "author-cache").apply { mkdirs() }
    private val memoryAuthors = ConcurrentHashMap<String, AuthorHit>()
    private val memoryWorks = ConcurrentHashMap<String, WorkHit>()
    private val memoryLabels = ConcurrentHashMap<String, String>()

    // ------------------------------------------------------------------
    // Поиск
    // ------------------------------------------------------------------

    suspend fun searchAuthors(query: String, limit: Int = 20): List<AuthorHit> =
        withContext(Dispatchers.IO) {
            val ids = searchIds(query, limit * 3)
            if (ids.isEmpty()) return@withContext emptyList()
            val entities = entities(ids, CLAIMS)
            val humans = ids.filter { isHuman(entities[it]) }
            val labels = labelsOf(entities, humans)
            humans.take(limit).mapNotNull { qid ->
                toAuthor(entities[qid], labels)
            }
        }

    suspend fun searchWorks(query: String, limit: Int = 20): List<WorkHit> =
        withContext(Dispatchers.IO) {
            val ids = searchIds(query, limit * 3)
            if (ids.isEmpty()) return@withContext emptyList()
            val entities = entities(ids, CLAIMS)
            val works = ids.filter { !isHuman(entities[it]) && hasAuthor(entities[it]) }
            val labels = labelsOf(entities, works)
            val authorNames = authorNames(entities, works)
            works.take(limit).mapNotNull { qid ->
                toWork(entities[qid], labels, authorNames)
            }
        }

    // ------------------------------------------------------------------
    // Карточки
    // ------------------------------------------------------------------

    suspend fun author(qid: String): AuthorHit? = withContext(Dispatchers.IO) {
        memoryAuthors[qid]?.let { return@withContext it }
        cachedAuthor(qid)?.let {
            memoryAuthors[qid] = it
            return@withContext it
        }
        val entity = entities(listOf(qid), CLAIMS)[qid] ?: return@withContext null
        val labels = labelsOf(mapOf(qid to entity), listOf(qid))
        val author = toAuthor(entity, labels) ?: return@withContext null
        val withSummary = author.copy(summary = summaryOf(author))
        memoryAuthors[qid] = withSummary
        storeAuthor(withSummary)
        withSummary
    }

    suspend fun work(qid: String): WorkHit? = withContext(Dispatchers.IO) {
        memoryWorks[qid]?.let { return@withContext it }
        cachedWork(qid)?.let {
            memoryWorks[qid] = it
            return@withContext it
        }
        val entity = entities(listOf(qid), CLAIMS)[qid] ?: return@withContext null
        val labels = labelsOf(mapOf(qid to entity), listOf(qid))
        val authorNames = authorNames(mapOf(qid to entity), listOf(qid))
        val work = toWork(entity, labels, authorNames) ?: return@withContext null
        memoryWorks[qid] = work
        storeWork(work)
        work
    }

    suspend fun worksOf(qid: String, limit: Int = 200): List<WorkHit> =
        withContext(Dispatchers.IO) {
            val ids = sparqlWorks(qid, limit)
            if (ids.isEmpty()) return@withContext emptyList()
            val entities = entities(ids, CLAIMS)
            val labels = labelsOf(entities, ids)
            ids.mapNotNull { toWork(entities[it], labels, emptyMap()) }
                .map { it.copy(author = qid) }
                // В Wikidata одно и то же произведение бывает в издании,
                // переводе и оригинале — оставляем одну карточку, лучше с годом.
                .groupBy { it.title.lowercase().replace('ё', 'е') }
                .map { (_, group) ->
                    group.maxByOrNull { (if (it.year != null) 2 else 0) + if (it.description.isNotBlank()) 1 else 0 }!!
                }
                .sortedBy { it.year ?: Int.MAX_VALUE }
        }

    suspend fun worksCount(qid: String): Int = withContext(Dispatchers.IO) {
        sparqlWorksCount(qid)
    }

    // ------------------------------------------------------------------
    // Wikidata
    // ------------------------------------------------------------------

    private fun searchIds(query: String, limit: Int): List<String> {
        val url = "$WIKIDATA?action=wbsearchentities&format=json" +
            "&language=ru&uselang=ru&type=item&limit=${limit.coerceAtMost(50)}" +
            "&search=" + encode(query)
        val json = getJson(url)
        val array = json.optJSONArray("search") ?: return emptyList()
        return (0 until array.length()).mapNotNull {
            array.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() }
        }
    }

    private fun entities(ids: List<String>, claims: String): Map<String, JSONObject> {
        val result = HashMap<String, JSONObject>()
        for (batch in ids.chunked(40)) {
            val url = "$WIKIDATA?action=wbgetentities&format=json&languages=ru|en" +
                "&props=labels|descriptions|sitelinks|claims&claims=$claims" +
                "&ids=" + batch.joinToString("|")
            val json = getJson(url)
            val map = json.optJSONObject("entities") ?: continue
            map.keys().forEach { key ->
                map.optJSONObject(key)?.let { result[key] = it }
            }
        }
        return result
    }

    private fun labelsOf(entities: Map<String, JSONObject>, ids: List<String>): Map<String, String> {
        val needed = HashSet<String>()
        for (id in ids) {
            val entity = entities[id] ?: continue
            values(entity, "P27").forEach { needed.add(it) }
            values(entity, "P106").forEach { needed.add(it) }
            values(entity, "P136").forEach { needed.add(it) }
        }
        needed.removeAll(memoryLabels.keys)
        if (needed.isNotEmpty()) {
            for (batch in needed.toList().chunked(40)) {
                val url = "$WIKIDATA?action=wbgetentities&format=json&languages=ru|en" +
                    "&props=labels&ids=" + batch.joinToString("|")
                val json = getJson(url)
                val map = json.optJSONObject("entities") ?: continue
                map.keys().forEach { key ->
                    val label = map.optJSONObject(key)?.let(::labelOf)
                    if (!label.isNullOrBlank()) memoryLabels[key] = label
                }
            }
        }
        return memoryLabels
    }

    private fun authorNames(
        entities: Map<String, JSONObject>,
        ids: List<String>,
    ): Map<String, String> {
        val authors = HashSet<String>()
        for (id in ids) {
            entities[id]?.let { values(it, "P50").forEach { qid -> authors.add(qid) } }
        }
        if (authors.isEmpty()) return emptyMap()
        val result = HashMap<String, String>()
        authors.forEach { qid ->
            memoryLabels[qid]?.let { result[qid] = it }
        }
        val missing = authors.filterNot { result.containsKey(it) }
        if (missing.isNotEmpty()) {
            val entities = entities(missing, "")
            missing.forEach { qid ->
                val label = entities[qid]?.let(::labelOf)
                if (!label.isNullOrBlank()) {
                    memoryLabels[qid] = label
                    result[qid] = label
                }
            }
        }
        return result
    }

    private fun toAuthor(entity: JSONObject?, labels: Map<String, String>): AuthorHit? {
        if (entity == null) return null
        val qid = entity.optString("id")
        val name = labelOf(entity).ifBlank { return null }
        val death = timeYear(entity, "P570")
        return AuthorHit(
            qid = qid,
            name = name,
            birth = timeYear(entity, "P569"),
            death = death,
            citizenship = values(entity, "P27").mapNotNull { labels[it] }.joinToString(", "),
            occupations = values(entity, "P106").mapNotNull { labels[it] }
                .distinct().take(6).joinToString(", "),
            summary = "",
            image = imageUrl(entity),
            ruwiki = ruwikiTitle(entity),
            pd = if (death != null && death <= 1955) "pd" else "unknown",
        )
    }

    private fun toWork(
        entity: JSONObject?,
        labels: Map<String, String>,
        authorNames: Map<String, String>,
    ): WorkHit? {
        if (entity == null) return null
        val qid = entity.optString("id")
        val title = labelOf(entity).ifBlank { return null }
        val author = values(entity, "P50").firstOrNull().orEmpty()
        return WorkHit(
            qid = qid,
            author = author,
            title = title,
            year = timeYear(entity, "P577"),
            genre = values(entity, "P136").mapNotNull { labels[it] }.distinct().joinToString(", "),
            description = descriptionOf(entity),
            authorName = authorNames[author],
            ruwiki = ruwikiTitle(entity),
        )
    }

    private fun summaryOf(author: AuthorHit): String {
        val wiki = author.ruwiki
        if (wiki.isNotBlank()) {
            val url = "https://ru.wikipedia.org/api/rest_v1/page/summary/" +
                encode(wiki.replace(' ', '_'))
            val json = runCatching { getJson(url) }.getOrNull()
            val extract = json?.optString("extract").orEmpty()
            if (extract.isNotBlank()) return extract
        }
        return ""
    }

    // ------------------------------------------------------------------
    // SPARQL: произведения автора
    // ------------------------------------------------------------------

    private fun sparqlWorks(qid: String, limit: Int): List<String> {
        // Только литературные произведения: без фильма по мотивам и экранизаций.
        val typed = worksQuery(qid, limit, literaryOnly = true)
        if (typed.size >= 3) return typed
        return worksQuery(qid, limit, literaryOnly = false)
    }

    private fun worksQuery(qid: String, limit: Int, literaryOnly: Boolean): List<String> {
        val filter = if (literaryOnly) {
            "?w wdt:P31/wdt:P279* wd:Q7725634 ."
        } else {
            ""
        }
        val query = """
            PREFIX wd: <http://www.wikidata.org/entity/>
            PREFIX wdt: <http://www.wikidata.org/prop/direct/>
            SELECT DISTINCT ?w WHERE { ?w wdt:P50 wd:$qid . $filter } LIMIT $limit
        """.trimIndent()
        val json = postSparql(query) ?: return emptyList()
        val bindings = json.optJSONObject("results")?.optJSONArray("bindings") ?: return emptyList()
        return (0 until bindings.length()).mapNotNull {
            bindings.optJSONObject(it)?.optJSONObject("w")?.optString("value")
                ?.substringAfterLast('/')
        }
    }

    private fun sparqlWorksCount(qid: String): Int {
        val typed = countQuery(qid, literaryOnly = true)
        if (typed >= 3) return typed
        return countQuery(qid, literaryOnly = false)
    }

    private fun countQuery(qid: String, literaryOnly: Boolean): Int {
        val filter = if (literaryOnly) {
            "?w wdt:P31/wdt:P279* wd:Q7725634 ."
        } else {
            ""
        }
        val query = """
            PREFIX wd: <http://www.wikidata.org/entity/>
            PREFIX wdt: <http://www.wikidata.org/prop/direct/>
            SELECT (COUNT(DISTINCT ?w) AS ?c) WHERE { ?w wdt:P50 wd:$qid . $filter }
        """.trimIndent()
        val json = postSparql(query) ?: return 0
        val bindings = json.optJSONObject("results")?.optJSONArray("bindings") ?: return 0
        val value = bindings.optJSONObject(0)?.optJSONObject("c")?.optString("value")
        return value?.toIntOrNull() ?: 0
    }

    private fun postSparql(query: String): JSONObject? {
        for (endpoint in listOf(QLEVER, WDQS)) {
            val result = runCatching {
                if (endpoint == QLEVER) {
                    postJson(endpoint, query, "application/sparql-query")
                } else {
                    getJson(endpoint + "?format=json&query=" + encode(query))
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    // ------------------------------------------------------------------
    // Кэш карточек (копейки: один JSON на автора/произведение)
    // ------------------------------------------------------------------

    private fun authorFile(qid: String) = File(cacheDir, "a_$qid.json")
    private fun workFile(qid: String) = File(cacheDir, "w_$qid.json")

    private fun cachedAuthor(qid: String): AuthorHit? = readCache(authorFile(qid))?.let { json ->
        AuthorHit(
            qid = qid,
            name = json.optString("name"),
            birth = json.optIntOrNull("birth"),
            death = json.optIntOrNull("death"),
            citizenship = json.optString("citizenship"),
            occupations = json.optString("occupations"),
            summary = json.optString("summary"),
            image = json.optString("image"),
            ruwiki = json.optString("ruwiki"),
            pd = json.optString("pd"),
        )
    }

    private fun storeAuthor(author: AuthorHit) {
        val json = JSONObject()
            .put("name", author.name)
            .put("birth", author.birth)
            .put("death", author.death)
            .put("citizenship", author.citizenship)
            .put("occupations", author.occupations)
            .put("summary", author.summary)
            .put("image", author.image)
            .put("ruwiki", author.ruwiki)
            .put("pd", author.pd)
        runCatching { authorFile(author.qid).writeText(json.toString()) }
    }

    private fun cachedWork(qid: String): WorkHit? = readCache(workFile(qid))?.let { json ->
        WorkHit(
            qid = qid,
            author = json.optString("author"),
            title = json.optString("title"),
            year = json.optIntOrNull("year"),
            genre = json.optString("genre"),
            description = json.optString("description"),
            authorName = json.optString("authorName").ifBlank { null },
            ruwiki = json.optString("ruwiki"),
        )
    }

    private fun storeWork(work: WorkHit) {
        val json = JSONObject()
            .put("author", work.author)
            .put("title", work.title)
            .put("year", work.year)
            .put("genre", work.genre)
            .put("description", work.description)
            .put("authorName", work.authorName)
            .put("ruwiki", work.ruwiki)
        runCatching { workFile(work.qid).writeText(json.toString()) }
    }

    private fun readCache(file: File): JSONObject? {
        if (!file.isFile) return null
        if (System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }

    // ------------------------------------------------------------------
    // Мелочи
    // ------------------------------------------------------------------

    private fun isHuman(entity: JSONObject?): Boolean {
        if (entity == null) return false
        val types = values(entity, "P31")
        if (types.isNotEmpty() && "Q5" !in types) return false
        return values(entity, "P106").isNotEmpty() || types.contains("Q5")
    }

    private fun hasAuthor(entity: JSONObject?): Boolean {
        if (entity == null) return false
        return values(entity, "P50").isNotEmpty() ||
            values(entity, "P577").isNotEmpty() ||
            values(entity, "P136").isNotEmpty()
    }

    private fun values(entity: JSONObject, prop: String): List<String> {
        val claims = entity.optJSONObject("claims")?.optJSONArray(prop) ?: return emptyList()
        val result = ArrayList<String>(claims.length())
        for (index in 0 until claims.length()) {
            val value = claims.optJSONObject(index)
                ?.optJSONObject("mainsnak")?.optJSONObject("datavalue")
                ?.opt("value") ?: continue
            if (value is JSONObject) {
                value.optString("id").takeIf { it.isNotBlank() }?.let(result::add)
            }
        }
        return result
    }

    private fun timeYear(entity: JSONObject, prop: String): Int? {
        val claims = entity.optJSONObject("claims")?.optJSONArray(prop) ?: return null
        for (index in 0 until claims.length()) {
            val value = claims.optJSONObject(index)
                ?.optJSONObject("mainsnak")?.optJSONObject("datavalue")
                ?.optJSONObject("value") ?: continue
            val time = value.optString("time").removePrefix("+")
            time.substringBefore('-').toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun labelOf(entity: JSONObject): String {
        val labels = entity.optJSONObject("labels") ?: return ""
        for (code in listOf("ru", "en")) {
            labels.optJSONObject(code)?.optString("value")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun descriptionOf(entity: JSONObject): String {
        val descriptions = entity.optJSONObject("descriptions") ?: return ""
        for (code in listOf("ru", "en")) {
            descriptions.optJSONObject(code)?.optString("value")
                ?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun ruwikiTitle(entity: JSONObject): String =
        entity.optJSONObject("sitelinks")?.optJSONObject("ruwiki")?.optString("title").orEmpty()

    private fun imageUrl(entity: JSONObject): String {
        val names = values(entity, "P18")
        val name = names.firstOrNull() ?: return ""
        return "https://commons.wikimedia.org/wiki/Special:FilePath/" +
            encode(name.replace(' ', '_')) + "?width=400"
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun getJson(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("Сервис ответил $code")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun postJson(url: String, body: String, contentType: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.doOutput = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Content-Type", contentType)
        connection.setRequestProperty("Accept", "application/sparql-results+json")
        try {
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            if (code !in 200..299) error("Сервис ответил $code")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val WIKIDATA = "https://www.wikidata.org/w/api.php"
        const val QLEVER = "https://qlever.dev/api/wikidata/"
        const val WDQS = "https://query.wikidata.org/sparql"
        const val USER_AGENT = "vtext/1.0 (https://github.com/radiohd-rf/vtext)"
        const val CLAIMS = "P31|P569|P570|P18|P27|P106|P50|P577|P136"
        const val CACHE_TTL_MS = 14L * 24 * 60 * 60 * 1000
    }
}
