"""Дополняет catalog.json описаниями из собранных EPUB (dc:description).

Запуск после build_books.py:
    python tools/books/enrich_catalog.py
"""

from __future__ import annotations

import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "out"


def description_of(epub: Path) -> str:
    try:
        with zipfile.ZipFile(epub) as archive:
            opf = archive.read("OEBPS/content.opf").decode("utf-8")
    except Exception:
        return ""
    match = re.search(r"<dc:description>(.*?)</dc:description>", opf, re.S)
    if not match:
        return ""
    text = re.sub(r"<[^>]+>", "", match.group(1))
    return text.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").strip()


def main() -> int:
    catalog = OUT / "catalog.json"
    if not catalog.is_file():
        print("нет catalog.json — сначала соберите книги")
        return 1
    entries = json.loads(catalog.read_text(encoding="utf-8"))
    filled = 0
    for entry in entries:
        epub = OUT / entry.get("file", "")
        if not epub.is_file():
            continue
        description = description_of(epub)
        if description:
            entry["description"] = description
            filled += 1
    catalog.write_text(json.dumps(entries, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"описаний: {filled} из {len(entries)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
