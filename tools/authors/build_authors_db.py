"""Сборка базы российских авторов и их произведений.

Источники:
  * Wikidata (SPARQL + wbgetentities) — имена, даты, гражданство, профессии,
    ссылки на руВики, изображения, произведения (P50) с датами публикации;
  * ru.wikipedia.org (prop=extracts) — краткие статьи для авторов и произведений.

Результат: SQLite с FTS4 и zip-архив.

Запуск:
    python build_authors_db.py            # полный прогон
    python build_authors_db.py --limit 300  # быстрая проверка конвейера

Все ответы API кэшируются в tools/authors/cache, поэтому повторный запуск
не ходит в сеть.
"""

from __future__ import annotations

import argparse
import hashlib
import http.client
import json
import os
import re
import sqlite3
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
CACHE = ROOT / "cache"
OUT = ROOT / "out"

UA = "vtext-authorbase/1.0 (https://github.com/radiohd-rf/vtext)"
WIKIDATA = "https://www.wikidata.org/w/api.php"
SPARQL = "https://query.wikidata.org/sparql"
QLEVER = "https://qlever.dev/api/wikidata/"
RUWIKI = "https://ru.wikipedia.org/w/api.php"

OCCUPATIONS = {
    "Q36180": "писатель",
    "Q49757": "поэт",
    "Q6625963": "романист",
    "Q214917": "драматург",
}
CITIZENSHIPS = {
    "Q159": "Россия",
    "Q15180": "СССР",
    "Q34266": "Российская империя",
}

PREFIXES = """PREFIX wd: <http://www.wikidata.org/entity/>
PREFIX wdt: <http://www.wikidata.org/prop/direct/>"""

AUTHORS_QUERY = PREFIXES + """
SELECT DISTINCT ?p WHERE {{
  VALUES ?occ0 {{ wd:Q36180 wd:Q49757 wd:Q6625963 wd:Q214917 }}
  ?p wdt:P106 ?occ0 ;
     wdt:P27 ?cit .
  VALUES ?cit {{ wd:Q159 wd:Q15180 wd:Q34266 }}
}} ORDER BY ?p LIMIT {limit} OFFSET {offset}
"""

WORKS_QUERY = PREFIXES + """
SELECT DISTINCT ?w ?a WHERE {{
  VALUES ?a {{ {authors} }}
  ?w wdt:P50 ?a .
}}"""



def log(message: str) -> None:
    print(message, flush=True)


def http_json(url: str, data: dict | None = None, retries: int = 6) -> dict:
    for attempt in range(1, retries + 1):
        try:
            if data is None:
                request = urllib.request.Request(url, headers={"User-Agent": UA})
            else:
                request = urllib.request.Request(
                    url,
                    data=urllib.parse.urlencode(data).encode("utf-8"),
                    headers={"User-Agent": UA, "Content-Type": "application/x-www-form-urlencoded"},
                )
            with urllib.request.urlopen(request, timeout=90) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            if error.code in (429, 500, 502, 503, 504) and attempt < retries:
                wait = min(30, 2 * attempt)
                log(f"  HTTP {error.code}, ждём {wait}с и повторяем…")
                time.sleep(wait)
                continue
            raise
        except (
            urllib.error.URLError,
            http.client.HTTPException,
            ConnectionError,
            OSError,
            TimeoutError,
            json.JSONDecodeError,
        ) as error:
            if attempt < retries:
                wait = min(30, 2 * attempt)
                log(f"  сеть/JSON: {error}, ждём {wait}с…")
                time.sleep(wait)
                continue
            raise
    raise RuntimeError("не удалось выполнить запрос")


def cached_json(name: str, producer) -> dict:
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / name
    if path.is_file():
        with path.open("r", encoding="utf-8") as handle:
            return json.load(handle)
    data = producer()
    with path.open("w", encoding="utf-8") as handle:
        json.dump(data, handle, ensure_ascii=False)
    return data


def sparql(query: str, cache_key: str) -> dict:
    url = SPARQL + "?" + urllib.parse.urlencode({"format": "json", "query": query})
    return cached_json(cache_key, lambda: http_json(url))


def sparql_qlever(query: str, cache_key: str) -> dict:
    """QLever: тот же Wikidata, но быстрее и с устойчивой пагинацией."""

    def run() -> dict:
        for attempt in range(1, 6):
            try:
                request = urllib.request.Request(
                    QLEVER,
                    data=query.encode("utf-8"),
                    headers={
                        "Content-Type": "application/sparql-query",
                        "Accept": "application/sparql-results+json",
                        "User-Agent": UA,
                    },
                )
                with urllib.request.urlopen(request, timeout=120) as response:
                    return json.loads(response.read().decode("utf-8"))
            except urllib.error.HTTPError as error:
                if error.code in (429, 500, 502, 503, 504) and attempt < 5:
                    time.sleep(min(30, 2 * attempt))
                    continue
                raise
            except (
                urllib.error.URLError,
                http.client.HTTPException,
                ConnectionError,
                OSError,
                TimeoutError,
                json.JSONDecodeError,
            ):
                if attempt < 5:
                    time.sleep(min(30, 2 * attempt))
                    continue
                raise
        raise RuntimeError("QLever не ответил")

    return cached_json(cache_key, run)


def chunks(items: list[str], size: int):
    for index in range(0, len(items), size):
        yield items[index:index + size]


def fetch_entities(qids: list[str], props: str, claims: str | None = None) -> dict:
    result = {}
    for batch in chunks(qids, 45):
        params = {
            "action": "wbgetentities",
            "format": "json",
            "ids": "|".join(batch),
            "props": props,
            "languages": "ru|en",
        }
        if claims:
            params["claims"] = claims
        key = "ent_" + hashlib.md5(
            ("|".join(batch) + props + (claims or "")).encode("utf-8")
        ).hexdigest() + ".json"
        data = cached_json(key, lambda p=params: http_json(WIKIDATA + "?" + urllib.parse.urlencode(p)))
        result.update(data.get("entities", {}))
        time.sleep(0.05)
    return result


def fetch_extracts(titles: list[str]) -> dict[str, str]:
    """Краткие статьи руВики: первые абзацы. Возвращает title -> текст."""
    result: dict[str, str] = {}
    unique = [title for title in dict.fromkeys(titles) if title]
    for batch in chunks(unique, 20):
        key = "ex_" + hashlib.md5("|".join(batch).encode("utf-8")).hexdigest() + ".json"
        data = cached_json(
            key,
            lambda b=batch: http_json(
                RUWIKI,
                {
                    "action": "query",
                    "format": "json",
                    "prop": "extracts",
                    "exintro": "1",
                    "explaintext": "1",
                    "exlimit": "max",
                    "redirects": "1",
                    "titles": "|".join(b),
                },
            ),
        )
        pages = data.get("query", {}).get("pages", {})
        normalized = {
            item.get("from"): item.get("to")
            for item in data.get("query", {}).get("normalized", [])
            if item.get("from") and item.get("to")
        }
        redirects = {
            item.get("from"): item.get("to")
            for item in data.get("query", {}).get("redirects", [])
            if item.get("from") and item.get("to")
        }
        by_title = {}
        for page in pages.values():
            text = (page.get("extract") or "").strip()
            if text:
                by_title[page.get("title", "")] = text
        for title in batch:
            resolved = normalized.get(title, title)
            resolved = redirects.get(resolved, resolved)
            text = by_title.get(resolved)
            if text:
                result[title] = text
        time.sleep(0.05)
    return result


def claim_values(entity: dict, prop: str) -> list[dict]:
    claims = (entity.get("claims") or {}).get(prop) or []
    values = []
    for claim in claims:
        value = (claim.get("mainsnak") or {}).get("datavalue", {}).get("value")
        if value is not None:
            values.append(value)
    return values


def claim_time_year(entity: dict, prop: str) -> int | None:
    for value in claim_values(entity, prop):
        if isinstance(value, dict) and value.get("time"):
            stamp = value["time"].lstrip("+")
            year = stamp.split("-")[0]
            try:
                return int(year)
            except ValueError:
                continue
    return None


def label_of(entity: dict) -> str:
    labels = entity.get("labels") or {}
    for code in ("ru", "en"):
        value = labels.get(code, {}).get("value")
        if value:
            return value
    return ""


def description_of(entity: dict) -> str:
    descriptions = entity.get("descriptions") or {}
    for code in ("ru", "en"):
        value = descriptions.get(code, {}).get("value")
        if value:
            return value
    return ""


def ruwiki_title(entity: dict) -> str:
    return ((entity.get("sitelinks") or {}).get("ruwiki") or {}).get("title") or ""


def image_url(entity: dict) -> str:
    names = claim_values(entity, "P18")
    if not names:
        return ""
    name = str(names[0]).replace(" ", "_")
    return "https://commons.wikimedia.org/wiki/Special:FilePath/" + urllib.parse.quote(name) + "?width=400"


LATIN = re.compile(r"[A-Za-z]")


def normalize_person_name(name: str) -> str:
    """«Пушкин, Виктор Васильевич» → «Виктор Васильевич Пушкин»."""
    match = re.match(r"^([^,]+),\s*(.+)$", name)
    if match:
        return f"{match.group(2).strip()} {match.group(1).strip()}"
    return name.strip()


def normalize_search(text: str) -> str:
    """Ключ для поиска: нижний регистр, ё→е, без пунктуации."""
    text = text.lower().replace("ё", "е")
    text = re.sub(r"[^\w\s-]", " ", text, flags=re.UNICODE)
    return re.sub(r"\s+", " ", text).strip()


def looks_latin(text: str) -> bool:
    return bool(LATIN.search(text))


def strip_disambiguation(title: str) -> str:
    return re.sub(r"\s*\([^)]*\)\s*$", "", title).strip()


def pd_status(death_year: int | None) -> str:
    if death_year is None:
        return "unknown"
    return "pd" if death_year <= 1955 else "copyright"


def build_summary(entity: dict, extract: str, occupation_labels: list[str], citizenship_labels: list[str]) -> str:
    if extract:
        return extract
    # Запасной вариант: короткая справка из фактов.
    parts = []
    if citizenship_labels:
        parts.append(", ".join(citizenship_labels))
    if occupation_labels:
        parts.append(", ".join(occupation_labels))
    years = []
    birth = claim_time_year(entity, "P569")
    death = claim_time_year(entity, "P570")
    if birth:
        years.append(str(birth))
    if death:
        years.append(str(death))
    head = " ".join(parts).strip()
    span = "–".join(years)
    if head and span:
        return f"{head} ({span})."
    if head:
        return head + "."
    if span:
        return f"Годы жизни: {span}."
    return ""


def collect_authors(limit: int | None) -> list[str]:
    """Постранично по возрастанию QID: OFFSET без сортировки даёт пересечения."""
    qids: list[str] = []
    offset = 0
    page = 4000
    while True:
        if limit is not None and len(qids) >= limit:
            break
        query = AUTHORS_QUERY.format(limit=page, offset=offset)
        data = sparql_qlever(query, f"authors_ql_p{page}_off{offset}.json")
        rows = data.get("results", {}).get("bindings", [])
        for row in rows:
            qids.append(row["p"]["value"].rsplit("/", 1)[-1])
        log(f"авторы: OFFSET {offset} → {len(rows)}, всего {len(qids)}")
        if len(rows) < page:
            break
        offset += page
        time.sleep(0.2)
    if limit is not None:
        qids = qids[:limit]
    return qids


def collect_works(author_qids: set[str]) -> list[tuple[str, str]]:
    """По частям авторов: VALUES + P50, без OFFSET (он даёт дубли и пропуски)."""
    pairs: list[tuple[str, str]] = []
    seen: set[tuple[str, str]] = set()
    ordered = sorted(author_qids)
    chunk = 150
    total = (len(ordered) + chunk - 1) // chunk
    for index in range(total):
        part = ordered[index * chunk:(index + 1) * chunk]
        values = " ".join(f"wd:{qid}" for qid in part)
        query = WORKS_QUERY.format(authors=values)
        data = sparql_qlever(query, f"works_ql_chunk_{index:04d}.json")
        rows = data.get("results", {}).get("bindings", [])
        for row in rows:
            work = row["w"]["value"].rsplit("/", 1)[-1]
            author = row["a"]["value"].rsplit("/", 1)[-1]
            key = (work, author)
            if key not in seen:
                seen.add(key)
                pairs.append(key)
        log(f"произведения: часть {index + 1}/{total} → {len(rows)}, всего {len(pairs)}")
        time.sleep(0.15)
    return pairs


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--limit", type=int, default=None, help="только первые N авторов")
    parser.add_argument("--out", default=str(OUT))
    args = parser.parse_args()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    log("1/5 авторы: список QID")
    author_qids = collect_authors(args.limit)

    log("2/5 авторы: карточки Wikidata")
    entities = fetch_entities(
        author_qids,
        "labels|descriptions|sitelinks|claims",
        claims="P569|P570|P18|P27|P106",
    )

    # Названия профессий и гражданств: собираем все QID и тянем ярлыки.
    occupation_qids: set[str] = set(OCCUPATIONS)
    citizenship_qids: set[str] = set(CITIZENSHIPS)
    for qid in author_qids:
        entity = entities.get(qid, {})
        for value in claim_values(entity, "P106"):
            if isinstance(value, dict) and value.get("id"):
                occupation_qids.add(value["id"])
        for value in claim_values(entity, "P27"):
            if isinstance(value, dict) and value.get("id"):
                citizenship_qids.add(value["id"])

    log(f"   профессий: {len(occupation_qids)}, гражданств: {len(citizenship_qids)}")
    labels_entities = fetch_entities(
        sorted(occupation_qids | citizenship_qids), "labels"
    )
    occ_labels = {qid: label_of(labels_entities.get(qid, {})) or qid for qid in occupation_qids}
    cit_labels = {qid: label_of(labels_entities.get(qid, {})) or qid for qid in citizenship_qids}

    log("3/5 авторы: статьи руВики")
    titles = [ruwiki_title(entities.get(qid, {})) for qid in author_qids]
    extracts = fetch_extracts([title for title in titles if title])

    authors = []
    for qid in author_qids:
        entity = entities.get(qid, {})
        name = normalize_person_name(label_of(entity))
        if not name:
            continue
        occ = [
            occ_labels.get(value.get("id"), value.get("id"))
            for value in claim_values(entity, "P106")
            if isinstance(value, dict) and value.get("id")
        ]
        cit = [
            cit_labels.get(value.get("id"), value.get("id"))
            for value in claim_values(entity, "P27")
            if isinstance(value, dict) and value.get("id")
        ]
        # Профессии — только из нашего набора, остальные тоже полезны, но
        # ограничимся первыми пятью, чтобы не разрасталась карточка.
        occ_unique = list(dict.fromkeys(occ))[:6]
        cit_unique = list(dict.fromkeys(cit))
        death = claim_time_year(entity, "P570")
        authors.append(
            {
                "qid": qid,
                "name": name,
                "name_norm": normalize_search(name),
                "birth": claim_time_year(entity, "P569"),
                "death": death,
                "citizenship": ", ".join(cit_unique),
                "occupations": ", ".join(occ_unique),
                "ruwiki": ruwiki_title(entity),
                "image": image_url(entity),
                "summary": build_summary(entity, extracts.get(ruwiki_title(entity), ""), occ_unique, cit_unique),
                "pd": pd_status(death),
            }
        )
    log(f"   авторов в базе: {len(authors)}")

    log("4/5 произведения")
    author_set = {author["qid"] for author in authors}
    pairs = collect_works(author_set)
    work_qids = sorted({work for work, _ in pairs})
    log(f"   произведений: {len(work_qids)}")
    work_entities = fetch_entities(
        work_qids,
        "labels|descriptions|sitelinks|claims",
        claims="P577|P136|P50",
    )
    work_titles = [ruwiki_title(work_entities.get(qid, {})) for qid in work_qids]
    work_extracts = fetch_extracts([title for title in work_titles if title])
    genre_qids = set()
    for qid in work_qids:
        for value in claim_values(work_entities.get(qid, {}), "P136"):
            if isinstance(value, dict) and value.get("id"):
                genre_qids.add(value["id"])
    genre_entities = fetch_entities(sorted(genre_qids), "labels") if genre_qids else {}
    genre_labels = {qid: label_of(genre_entities.get(qid, {})) or qid for qid in genre_qids}

    works = []
    for work, author in pairs:
        entity = work_entities.get(work, {})
        title = label_of(entity)
        # Если название пришло на латинице, а статья есть в руВики — берём
        # русское название оттуда (без уточнения в скобках).
        wiki = ruwiki_title(entity)
        if not title and wiki:
            title = strip_disambiguation(wiki)
        elif looks_latin(title) and wiki:
            title = strip_disambiguation(wiki)
        if not title:
            continue
        # В Wikidata есть элементы для подстраниц Викитеки («…/Глава III»):
        # это не отдельные произведения, а главы книги. В справочнике они
        # давали десятки «Капитанских дочек» с подписью «Глава N».
        if "/" in title or "/" in wiki:
            continue
        year = claim_time_year(entity, "P577")
        genres = [
            genre_labels.get(value.get("id"), value.get("id"))
            for value in claim_values(entity, "P136")
            if isinstance(value, dict) and value.get("id")
        ]
        description = work_extracts.get(ruwiki_title(entity), "") or description_of(entity)
        works.append(
            {
                "qid": work,
                "author": author,
                "title": title,
                "title_norm": normalize_search(title),
                "year": year,
                "genre": ", ".join(dict.fromkeys(genres)),
                "description": description,
                "ruwiki": ruwiki_title(entity),
            }
        )
    log(f"   произведений в базе: {len(works)}")

    log("5/5 SQLite")
    db_path = out_dir / "authors.db"
    if db_path.exists():
        db_path.unlink()
    connection = sqlite3.connect(db_path)
    connection.executescript(
        """
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;
        CREATE TABLE authors(
            id INTEGER PRIMARY KEY,
            qid TEXT UNIQUE NOT NULL,
            name TEXT NOT NULL,
            name_norm TEXT,
            birth INTEGER,
            death INTEGER,
            citizenship TEXT,
            occupations TEXT,
            ruwiki TEXT,
            image TEXT,
            summary TEXT,
            pd TEXT
        );
        CREATE TABLE works(
            id INTEGER PRIMARY KEY,
            qid TEXT,
            author TEXT,
            title TEXT NOT NULL,
            title_norm TEXT,
            year INTEGER,
            genre TEXT,
            description TEXT,
            ruwiki TEXT
        );
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
        CREATE VIRTUAL TABLE authors_fts USING fts4(name, summary, content="authors", tokenize=unicode61);
        CREATE VIRTUAL TABLE works_fts USING fts4(title, description, content="works", tokenize=unicode61);
        """
    )
    connection.executemany(
        "INSERT INTO authors(qid, name, name_norm, birth, death, citizenship, occupations, ruwiki, image, summary, pd) "
        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        [
            (
                a["qid"], a["name"], a["name_norm"], a["birth"], a["death"],
                a["citizenship"], a["occupations"], a["ruwiki"], a["image"],
                a["summary"], a["pd"],
            )
            for a in authors
        ],
    )

    connection.executemany(
        "INSERT INTO works(qid, author, title, title_norm, year, genre, description, ruwiki) "
        "VALUES(?, ?, ?, ?, ?, ?, ?, ?)",
        [
            (w["qid"], w["author"], w["title"], w["title_norm"], w["year"],
             w["genre"], w["description"], w["ruwiki"])
            for w in works
        ],
    )
    # FTS4 с content= хранит только индекс, текст лежит один раз в самой таблице.
    connection.execute("INSERT INTO authors_fts(authors_fts) VALUES('rebuild')")
    connection.execute("INSERT INTO works_fts(works_fts) VALUES('rebuild')")
    connection.executemany(
        "INSERT INTO meta(key, value) VALUES(?, ?)",
        [
            ("authors", str(len(authors))),
            ("works", str(len(works))),
            ("built", time.strftime("%Y-%m-%d %H:%M:%S")),
            ("source", "Wikidata (CC0) + ru.wikipedia.org (CC BY-SA 4.0)"),
        ],
    )
    connection.execute("CREATE INDEX works_author ON works(author)")
    connection.execute("CREATE INDEX works_title_norm ON works(title_norm)")
    connection.execute("CREATE INDEX works_year ON works(year)")
    connection.execute("CREATE INDEX authors_name ON authors(name)")
    connection.execute("CREATE INDEX authors_name_norm ON authors(name_norm)")
    connection.commit()
    connection.execute("VACUUM")
    connection.close()

    zip_path = out_dir / "authors-db.zip"
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        archive.write(db_path, "authors.db")

    size_mb = zip_path.stat().st_size / 1e6
    db_mb = db_path.stat().st_size / 1e6
    with_summary = sum(1 for a in authors if len(a["summary"]) > 80)
    with_works = len({w["author"] for w in works})
    log("готово")
    log(f"  авторов: {len(authors)} (со статьёй: {with_summary}, с произведениями: {with_works})")
    log(f"  произведений: {len(works)} (с датой: {sum(1 for w in works if w['year'])}, "
        f"с описанием: {sum(1 for w in works if w['description'])})")
    log(f"  база: {db_mb:.1f} МБ, архив: {size_mb:.1f} МБ → {zip_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
