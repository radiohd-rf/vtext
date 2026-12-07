"""Пересчитывает описания книг школьной базы с учётом автора.

Почему: ключ кэша Wikidata раньше был только названием. У двух «Детств»
(Толстого и Горького) оказался один файл `desc_Детство.json`, поэтому
«Детство» Горького получило описание «повесть Льва Толстого».
Теперь ключ включает фамилию автора, а этот скрипт переписывает
`catalog.json` и `dc:description` внутри EPUB.

    python fix_descriptions.py [--dry]
"""

from __future__ import annotations

import json
import re
import shutil
import sys
import zipfile
from pathlib import Path

import build_books as bb

BOOKS = Path(r"D:\YandexDisk\vtext\books")
CATALOG = BOOKS / "catalog.json"


def patch_epub(path: Path, description: str) -> bool:
    """Переписывает <dc:description> в content.opf, не трогая остальное."""
    with zipfile.ZipFile(path) as source:
        entries = [(info, source.read(info.filename)) for info in source.infolist()]

    changed = False
    updated: list[tuple[zipfile.ZipInfo, bytes]] = []
    for info, data in entries:
        if info.filename.endswith(".opf"):
            text = data.decode("utf-8")
            replaced, count = re.subn(
                r"<dc:description>.*?</dc:description>",
                "<dc:description>" + escape(description) + "</dc:description>",
                text,
                flags=re.S,
            )
            if count == 0 and description:
                replaced = text.replace(
                    "<dc:language>",
                    "<dc:description>" + escape(description) + "</dc:description>\n    <dc:language>",
                    1,
                )
            if replaced != text:
                changed = True
                data = replaced.encode("utf-8")
        updated.append((info, data))

    if not changed:
        return False

    temp = path.with_suffix(".epub.tmp")
    with zipfile.ZipFile(temp, "w") as target:
        for info, data in updated:
            target.writestr(info, data)
    shutil.move(str(temp), str(path))
    return True


def escape(text: str) -> str:
    return (
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    )


def main() -> None:
    dry = "--dry" in sys.argv
    entries = json.loads(CATALOG.read_text(encoding="utf-8"))
    changed = 0
    for entry in entries:
        title = entry.get("title") or ""
        author = entry.get("author") or ""
        old = entry.get("description") or ""
        new = bb.work_description(author, title)
        if not new or new == old:
            continue
        print(f"{entry['file']}: {old!r} -> {new!r}")
        changed += 1
        if dry:
            continue
        entry["description"] = new
        epub = BOOKS / entry["file"]
        if epub.is_file() and not patch_epub(epub, new):
            print(f"  epub не обновлён: {entry['file']}")
    print(f"описаний изменено: {changed}")
    if changed and not dry:
        CATALOG.write_text(
            json.dumps(entries, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )


if __name__ == "__main__":
    main()
