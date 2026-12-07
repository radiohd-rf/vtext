"""Сборка книг из Викитеки для публичной папки на Яндекс.Диске.

Берёт список произведений (школьная программа), проверяет страницы, вытаскивает
текст и собирает EPUB 3. Всё, что попадает в сборку, — общественное достояние;
каждая книга содержит титульную страницу со ссылкой на источник и лицензией.

Команды:
    python build_books.py resolve        # проверить, какие страницы есть
    python build_books.py build          # собрать книги в out/
    python build_books.py build --only "Пиковая дама"
"""

from __future__ import annotations

import argparse
import html as html_module
import json
import re
import sys
import time
import urllib.parse
import urllib.request
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

from bs4 import BeautifulSoup, NavigableString

API = "https://ru.wikisource.org/w/api.php"
WIKIDATA = "https://www.wikidata.org/w/api.php"
UA = "vtext-books/1.0 (https://github.com/radiohd-rf/vtext)"
ROOT = Path(__file__).resolve().parent
CACHE = ROOT / "cache"
OUT = ROOT / "out"

# Школьная программа: автор, название, страница Викитеки.
CATALOG: list[tuple[str, str, str]] = [
    ("А. С. Пушкин", "Евгений Онегин", "Евгений Онегин (Пушкин)"),
    ("А. С. Пушкин", "Капитанская дочка", "Капитанская дочка (Пушкин)"),
    ("А. С. Пушкин", "Дубровский", "Дубровский (Пушкин)"),
    ("А. С. Пушкин", "Пиковая дама", "Пиковая дама (Пушкин)"),
    ("А. С. Пушкин", "Повести покойного Ивана Петровича Белкина", "Повести покойного Ивана Петровича Белкина (Пушкин)"),
    ("М. Ю. Лермонтов", "Герой нашего времени", "Герой нашего времени (Лермонтов)"),
    ("М. Ю. Лермонтов", "Мцыри", "Мцыри (Лермонтов)"),
    ("М. Ю. Лермонтов", "Демон", "Демон (Лермонтов)"),
    ("Н. В. Гоголь", "Мёртвые души", "Мёртвые души (Гоголь)"),
    ("Н. В. Гоголь", "Ревизор", "Ревизор (Гоголь)"),
    ("Н. В. Гоголь", "Тарас Бульба", "Тарас Бульба (Гоголь)"),
    ("Н. В. Гоголь", "Шинель", "Шинель (Гоголь)"),
    ("А. С. Грибоедов", "Горе от ума", "Горе от ума (Грибоедов)"),
    ("Д. И. Фонвизин", "Недоросль", "Недоросль (Фонвизин)"),
    ("Н. М. Карамзин", "Бедная Лиза", "Бедная Лиза (Карамзин)"),
    ("И. С. Тургенев", "Отцы и дети", "Отцы и дети (Тургенев)"),
    ("И. С. Тургенев", "Муму", "Муму (Тургенев)"),
    ("И. А. Гончаров", "Обломов", "Обломов (Гончаров)"),
    ("А. Н. Островский", "Гроза", "Гроза (Островский)"),
    ("Ф. М. Достоевский", "Преступление и наказание", "Преступление и наказание (Достоевский)"),
    ("Ф. М. Достоевский", "Белые ночи", "Белые ночи (Достоевский)"),
    ("Л. Н. Толстой", "Война и мир", "Война и мир (Толстой)"),
    ("Л. Н. Толстой", "Детство", "Детство (Толстой)"),
    ("Л. Н. Толстой", "После бала", "После бала (Толстой)"),
    ("А. П. Чехов", "Вишнёвый сад", "Вишнёвый сад (Чехов)"),
    ("А. П. Чехов", "Хамелеон", "Хамелеон (Чехов)"),
    ("А. П. Чехов", "Тоска", "Тоска (Чехов)"),
    ("А. П. Чехов", "Смерть чиновника", "Смерть чиновника (Чехов)"),
    ("М. Е. Салтыков-Щедрин", "История одного города", "История одного города (Салтыков-Щедрин)"),
    ("Н. А. Некрасов", "Кому на Руси жить хорошо", "Кому на Руси жить хорошо (Некрасов)"),
    ("А. И. Куприн", "Гранатовый браслет", "Гранатовый браслет (Куприн)"),
    ("А. А. Блок", "Двенадцать", "Двенадцать (Блок)"),
    ("В. В. Маяковский", "Облако в штанах", "Облако в штанах (Маяковский)"),
    ("С. А. Есенин", "Анна Снегина", "Анна Снегина (Есенин)"),
    ("М. Горький", "Детство", "Детство (Горький)"),
    ("М. Горький", "На дне", "На дне (Горький)"),
    # Крылов: страница «Басни (Крылов)» — только оглавление со ссылками,
    # тексты басен лежат отдельными страницами. Нужен отдельный сборщик.
    ("В. А. Жуковский", "Светлана", "Светлана (Жуковский)"),
    ("И. Ильф, Е. Петров", "Двенадцать стульев", "Двенадцать стульев (Ильф и Петров)"),
]


@dataclass
class Block:
    kind: str  # "h", "p", "li"
    text: str


@dataclass
class Chapter:
    title: str
    blocks: list[Block] = field(default_factory=list)


@dataclass
class Book:
    author: str
    title: str
    page: str
    chapters: list[Chapter] = field(default_factory=list)
    description: str = ""

    @property
    def words(self) -> int:
        return sum(len(block.text.split()) for chapter in self.chapters for block in chapter.blocks)


def cached(name: str, validate, producer):
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / name
    if path.is_file():
        try:
            return json.loads(path.read_text(encoding="utf-8"))
        except Exception:
            path.unlink()
    data = producer()
    if not validate(data):
        return data
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    return data


def api(params: dict, retries: int = 5) -> dict:
    url = API + "?" + urllib.parse.urlencode(params)
    payload = urllib.parse.urlencode(params).encode("utf-8") if len(url) > 1800 else None
    for attempt in range(1, retries + 1):
        try:
            if payload is None:
                request = urllib.request.Request(url, headers={"User-Agent": UA})
            else:
                request = urllib.request.Request(
                    API, data=payload,
                    headers={"User-Agent": UA,
                             "Content-Type": "application/x-www-form-urlencoded"},
                )
            with urllib.request.urlopen(request, timeout=90) as response:
                return json.loads(response.read().decode("utf-8"))
        except Exception:
            if attempt == retries:
                raise
            time.sleep(min(20, 2 * attempt))
    raise RuntimeError("api")


def wikidata(params: dict, retries: int = 5) -> dict:
    url = WIKIDATA + "?" + urllib.parse.urlencode(params)
    for attempt in range(1, retries + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(request, timeout=60) as response:
                return json.loads(response.read().decode("utf-8"))
        except Exception:
            if attempt == retries:
                raise
            time.sleep(min(15, 2 * attempt))
    raise RuntimeError("wikidata")


def page_exists(title: str) -> bool:
    data = api({
        "action": "query", "titles": title, "format": "json", "redirects": "1",
    })
    pages = data.get("query", {}).get("pages", {})
    return any("missing" not in page for page in pages.values())


def parse_page(title: str) -> dict | None:
    data = cached(
        "parse_" + re.sub(r"[^\w]+", "_", title)[:120] + ".json",
        lambda value: "parse" in value,
        lambda: api({
            "action": "parse", "page": title, "prop": "text", "format": "json",
            "formatversion": "2", "disableeditsection": "1", "disablelimitreport": "1",
        }),
    )
    return data.get("parse")


def subpages(root: str) -> list[str]:
    result: list[str] = []
    cont = ""
    while True:
        data = api({
            "action": "query", "list": "allpages", "apprefix": root + "/",
            "apnamespace": "0", "aplimit": "max", "format": "json",
        } | ({"apcontinue": cont} if cont else {}))
        result += [page["title"] for page in data.get("query", {}).get("allpages", [])]
        cont = data.get("continue", {}).get("apcontinue", "")
        if not cont:
            break
    return result


def redirect_titles(titles: list[str]) -> set[str]:
    """Какие из страниц являются перенаправлениями (в них нет текста)."""
    result: set[str] = set()
    for start in range(0, len(titles), 20):
        batch = titles[start:start + 20]
        data = api({
            "action": "query", "titles": "|".join(batch), "format": "json",
            "redirects": "1",
        })
        for item in data.get("query", {}).get("redirects", []):
            result.add(item.get("from", ""))
    return result


def text_of(element) -> str:
    parts = []
    for node in element.descendants:
        if isinstance(node, NavigableString):
            parts.append(str(node))
        elif getattr(node, "name", None) == "br":
            parts.append("\n")
    text = "".join(parts)
    text = text.replace("\u00a0", " ").replace("\u2009", " ").replace("\u202f", " ")
    text = re.sub(r"\[\s*\d+\s*\]", "", text)
    lines = [re.sub(r"[ \t]+", " ", line).strip() for line in text.split("\n")]
    return "\n".join(line for line in lines if line)


JUNK_SELECTORS = [
    "div.ws-noexport", "table.headertemplate", "table.header_notes",
    "div.ws-noexport", "sup.reference", "span.reference", "div.reference",
    "span.pagenumber", "div.noprint", "span.noprint", "div.searchaux",
    "span.cite-bracket", "div.mw-editsection", "style", "script",
    "table.navbox", "div.toc", "div.license", "div.licensetpl",
    "div.prp-pagequality-1", "span.prp-pagequality-1", "img", "figure",
    "div.redirectMsg", "link",
]


def extract_blocks(page_html: str) -> list[Block]:
    soup = BeautifulSoup(page_html, "lxml")
    body = soup.find("div", class_="mw-parser-output") or soup
    for selector in JUNK_SELECTORS:
        for element in body.select(selector):
            element.decompose()
    blocks: list[Block] = []
    for element in body.find_all(["h1", "h2", "h3", "h4", "center", "p", "li", "div"]):
        if element.name == "div":
            # В старых томах главы подписаны обычным <div>I.</div>.
            if element.find(["p", "div", "li", "h1", "h2", "h3"]):
                continue
            text = text_of(element).strip()
            if text and re.fullmatch(r"(ЧАСТЬ[^.\n]{0,40}\.?|[IVXLCDM]{1,7}\.?)", text, re.I):
                blocks.append(Block("h", text))
            continue
        text = text_of(element)
        if not text:
            continue
        if element.name == "center":
            # В старых текстах главы подписаны <center>I</center>, а не <h2>.
            if len(text) > 80:
                continue
            blocks.append(Block("h", text))
            continue
        kind = "h" if element.name.startswith("h") else ("li" if element.name == "li" else "p")
        blocks.append(Block(kind, text))
    return blocks


def split_chapters(default_title: str, blocks: list[Block]) -> list[Chapter]:
    chapters: list[Chapter] = []
    current = Chapter(default_title)
    for block in blocks:
        if block.kind == "h":
            if current.blocks:
                chapters.append(current)
            current = Chapter(block.text)
        else:
            current.blocks.append(block)
    if current.blocks:
        chapters.append(current)
    return chapters


def natural_key(text: str):
    return [int(part) if part.isdigit() else part.lower() for part in re.split(r"(\d+)", text)]


def clean_suffix(suffix: str) -> str:
    """Убирает из пути издания-пометки: «1837 (ДО)/Глава 1» → «Глава 1»."""
    parts = []
    for part in suffix.split("/"):
        part = part.strip()
        if not part:
            continue
        if re.fullmatch(r"(\d{4}.*|Версия \d+|СО|ДО|\(?СО\)?|\(?ДО\)?)", part):
            continue
        parts.append(part)
    return " · ".join(parts) if parts else suffix


def merge_short_leading(book: Book) -> Book:
    """Короткий первый фрагмент (эпиграф, посвящение) приклеиваем к первой главе."""
    while len(book.chapters) > 1:
        words = sum(len(block.text.split()) for block in book.chapters[0].blocks)
        if words >= 60:
            break
        head = book.chapters.pop(0)
        book.chapters[0].blocks = head.blocks + book.chapters[0].blocks
    return book


def work_description(author: str, title: str) -> str:
    """Короткое описание произведения из Wikidata.

    Берём только элементы, у которых в авторах (P50) есть этот писатель:
    иначе на «Двенадцать» приходит фильм Шумахера, на «Грозу» — погода,
    а на «Тоску» — опера Пуччини.
    """
    surname = (author.split()[-1] if author.split() else "").lower()

    def fetch():
        found = wikidata({
            "action": "wbsearchentities", "format": "json",
            "language": "ru", "uselang": "ru", "type": "item",
            "limit": "10", "search": title.strip(),
        })
        ids = [item.get("id") for item in found.get("search", []) if item.get("id")]
        if not ids:
            return {"description": ""}
        data = wikidata({
            "action": "wbgetentities", "format": "json", "languages": "ru|en",
            "props": "labels|descriptions|claims", "claims": "P50",
            "ids": "|".join(ids[:10]),
        })
        entities = data.get("entities", {})
        author_ids = set()
        for entity in entities.values():
            for claim in (entity.get("claims", {}).get("P50") or []):
                value = claim.get("mainsnak", {}).get("datavalue", {}).get("value", {})
                if isinstance(value, dict) and value.get("id"):
                    author_ids.add(value["id"])
        labels = {}
        if author_ids:
            names = wikidata({
                "action": "wbgetentities", "format": "json", "languages": "ru|en",
                "props": "labels", "ids": "|".join(sorted(author_ids)),
            })
            for qid, entity in names.get("entities", {}).items():
                for code in ("ru", "en"):
                    label = (entity.get("labels", {}).get(code) or {}).get("value")
                    if label:
                        labels[qid] = label.lower()
                        break
        best = ""
        for qid, entity in entities.items():
            author_ids_here = [
                claim.get("mainsnak", {}).get("datavalue", {}).get("value", {}).get("id")
                for claim in (entity.get("claims", {}).get("P50") or [])
            ]
            if not any(surname and surname in labels.get(aid, "") for aid in author_ids_here if aid):
                continue
            description = ""
            for code in ("ru", "en"):
                description = (entity.get("descriptions", {}).get(code) or {}).get("value") or ""
                if description:
                    break
            if not description:
                continue
            label = ""
            for code in ("ru", "en"):
                label = (entity.get("labels", {}).get(code) or {}).get("value") or ""
                if label:
                    break
            if label.lower() == title.lower():
                return {"description": description}
            if not best:
                best = description
        return {"description": best}

    data = cached(
        "desc_" + re.sub(r"[^\w]+", "_", (surname + "_" + title))[:100] + ".json",
        lambda value: isinstance(value, dict) and "description" in value,
        fetch,
    )
    return (data.get("description") or "").strip()


def build_book(author: str, title: str, page: str) -> Book | None:
    root = parse_page(page)
    if not root:
        print(f"  [нет] {page}")
        return None
    blocks = extract_blocks(root.get("text", ""))
    root_words = sum(len(block.text.split()) for block in blocks)
    if root_words >= 500:
        # Основная страница уже содержит книгу (а подстраницы — другие издания).
        book = Book(author=author, title=title, page=page,
                    description=work_description(author, title))
        book.chapters = split_chapters(title, blocks)
        return merge_short_leading(book) if book.chapters else None
    children = subpages(page)
    redirects = redirect_titles(children) if children else set()
    children = [child for child in children if child not in redirects]
    # Контейнеры (у них есть свои подстраницы) не берём: текст будет в листьях.
    leaves = [
        child for child in children
        if not any(other.startswith(child + "/") for other in children)
    ]
    leaves.sort(key=natural_key)

    book = Book(author=author, title=title, page=page,
                description=work_description(author, title))
    if leaves:
        for leaf in leaves:
            parsed = parse_page(leaf)
            if not parsed:
                continue
            leaf_blocks = extract_blocks(parsed.get("text", ""))
            if not leaf_blocks:
                continue
            suffix = clean_suffix(leaf[len(page):].lstrip("/"))
            parts = split_chapters(suffix or title, leaf_blocks)
            # Поэмы и романы в стихах дробятся на строфы: если почти все
            # фрагменты мелкие, склеиваем их в одну главу.
            if len(parts) >= 4:
                sizes = sorted(
                    sum(len(block.text.split()) for block in part.blocks)
                    for part in parts
                )
                if sizes[len(sizes) // 2] < 120:
                    parts = [Chapter(suffix or title, leaf_blocks)]
            if len(parts) > 1 and suffix:
                for part in parts:
                    if part.title != suffix:
                        part.title = f"{suffix} · {part.title}"
            book.chapters.extend(parts)
    else:
        book.chapters = split_chapters(title, blocks)
    if not book.chapters:
        return None
    return merge_short_leading(book)


def escape(text: str) -> str:
    return html_module.escape(text, quote=False)


def chapter_xhtml(chapter: Chapter, index: int) -> str:
    parts = [
        '<?xml version="1.0" encoding="utf-8"?>',
        '<!DOCTYPE html>',
        '<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="ru">',
        "<head><title>" + escape(chapter.title) + "</title>",
        '<link rel="stylesheet" type="text/css" href="style.css"/></head><body>',
        "<h2>" + escape(chapter.title) + "</h2>",
    ]
    for block in chapter.blocks:
        if block.kind == "li":
            parts.append("<p class=\"li\">— " + escape(block.text).replace("\n", "<br/>") + "</p>")
        elif "\n" in block.text:
            parts.append("<p class=\"verse\">" + escape(block.text).replace("\n", "<br/>") + "</p>")
        else:
            parts.append("<p>" + escape(block.text) + "</p>")
    parts.append("</body></html>")
    return "\n".join(parts)


def write_epub(book: Book, target: Path) -> None:
    identifier = "urn:vtext:wikisource:" + re.sub(r"[^\w]+", "-", book.page)
    source = "https://ru.wikisource.org/wiki/" + urllib.parse.quote(book.page.replace(" ", "_"))
    chapters = []
    for index, chapter in enumerate(book.chapters, start=1):
        name = f"ch{index:03d}.xhtml"
        chapters.append((name, chapter))
    manifest = "\n".join(
        f'    <item id="ch{index:03d}" href="{name}" media-type="application/xhtml+xml"/>'
        for index, (name, _) in enumerate(chapters, start=1)
    )
    spine = "\n".join(
        f'    <itemref idref="ch{index:03d}"/>'
        for index in range(1, len(chapters) + 1)
    )
    nav_items = "\n".join(
        f'      <li><a href="{name}">{escape(chapter.title)}</a></li>'
        for name, chapter in chapters
    )
    opf = f'''<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="bookid">{escape(identifier)}</dc:identifier>
    <dc:title>{escape(book.title)}</dc:title>
    <dc:creator>{escape(book.author)}</dc:creator>
    {f'<dc:description>{escape(book.description)}</dc:description>' if book.description else ''}
    <dc:language>ru</dc:language>
    <dc:source>{escape(source)}</dc:source>
    <dc:rights>Общественное достояние</dc:rights>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="css" href="style.css" media-type="text/css"/>
{manifest}
  </manifest>
  <spine>
{spine}
  </spine>
</package>'''
    nav = f'''<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="ru">
  <head><title>{escape(book.title)}</title></head>
  <body>
    <nav epub:type="toc" id="toc">
      <h1>Содержание</h1>
      <ol>
{nav_items}
      </ol>
    </nav>
  </body>
</html>'''
    css = '''body { font-family: Georgia, serif; line-height: 1.55; margin: 6%; }
h1 { font-size: 1.6em; text-align: center; }
h2 { font-size: 1.2em; margin-top: 1.6em; page-break-before: always; text-align: center; }
p { text-indent: 1.5em; text-align: justify; margin: 0.45em 0; }
p.verse { text-indent: 0; text-align: left; white-space: pre-wrap; }
p.li { text-indent: 0; }
.title h1 { margin-top: 24%; }
.title .author { text-align: center; font-size: 1.2em; }
.title .note { text-indent: 0; text-align: center; font-size: 0.85em; margin-top: 3em; }
'''
    container = '''<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>'''

    target.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("mimetype", "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        archive.writestr("META-INF/container.xml", container)
        archive.writestr("OEBPS/content.opf", opf)
        archive.writestr("OEBPS/nav.xhtml", nav)
        archive.writestr("OEBPS/style.css", css)
        for name, chapter in chapters:
            archive.writestr("OEBPS/" + name, chapter_xhtml(chapter, 0))


def safe_name(text: str) -> str:
    return re.sub(r"[^\w\- ]+", "", text).strip().replace(" ", "_")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["resolve", "build"])
    parser.add_argument("--only", default="")
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()

    entries = CATALOG
    if args.only:
        entries = [row for row in CATALOG if args.only.lower() in row[1].lower()]
    if args.limit:
        entries = entries[: args.limit]

    if args.command == "resolve":
        for author, title, page in entries:
            try:
                exists = page_exists(page)
                children = subpages(page) if exists else []
                leaves = [
                    child for child in children
                    if not any(other.startswith(child + "/") for other in children)
                ]
                print(f"{'есть' if exists else 'НЕТ ':4} | листьев {len(leaves):3} | {author} — {title} ({page})")
            except Exception as error:
                print(f"ошибка | {title}: {error}")
        return 0

    OUT.mkdir(parents=True, exist_ok=True)
    manifest = []
    for author, title, page in entries:
        print(f"== {author} — {title}")
        try:
            book = build_book(author, title, page)
        except Exception as error:
            print(f"  ошибка: {error}")
            continue
        if not book or book.words < 300:
            print(f"  пропуск: мало текста ({book.words if book else 0} слов)")
            continue
        name = f"{safe_name(author)}_-_{safe_name(title)}.epub"
        write_epub(book, OUT / name)
        manifest.append({
            "file": name,
            "author": author,
            "title": title,
            "chapters": len(book.chapters),
            "words": book.words,
            "source": "https://ru.wikisource.org/wiki/" + urllib.parse.quote(page.replace(" ", "_")),
            "license": "Общественное достояние",
        })
        print(f"  готово: {len(book.chapters)} глав, {book.words} слов → {name}")

    (OUT / "catalog.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(f"книг: {len(manifest)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
