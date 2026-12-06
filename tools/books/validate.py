"""Проверка собранных EPUB: структура, главы, объём текста.

Запуск:
    python tools/books/validate.py
"""

from __future__ import annotations

import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "out"


def text_words(xhtml: str) -> int:
    body = re.sub(r"<h2>.*?</h2>", " ", xhtml, flags=re.S)
    body = re.sub(r"<[^>]+>", " ", body)
    return len(body.split())


def main() -> int:
    books = sorted(OUT.glob("*.epub"))
    if not books:
        print("в out нет книг")
        return 1
    bad = []
    total_mb = 0.0
    print(f"{'глав':>5} {'слов':>8} {'МБ':>6}  книга")
    for book in books:
        total_mb += book.stat().st_size / (1024 * 1024)
        try:
            with zipfile.ZipFile(book) as archive:
                names = archive.namelist()
                if "mimetype" not in names:
                    bad.append((book.name, "нет mimetype"))
                    continue
                if archive.read("mimetype") != b"application/epub+zip":
                    bad.append((book.name, "неверный mimetype"))
                    continue
                chapters = sorted(n for n in names if re.fullmatch(r"OEBPS/ch\d+\.xhtml", n))
                if not chapters:
                    bad.append((book.name, "нет глав"))
                    continue
                words = 0
                empty = 0
                for name in chapters:
                    part = text_words(archive.read(name).decode("utf-8"))
                    words += part
                    if part == 0:
                        empty += 1
                if words < 500:
                    bad.append((book.name, f"мало текста: {words} слов"))
                if empty > len(chapters) // 4:
                    bad.append((book.name, f"пустых глав: {empty}"))
                print(f"{len(chapters):5} {words:8} {book.stat().st_size / (1024 * 1024):6.1f}  {book.stem}")
        except Exception as error:
            bad.append((book.name, f"ошибка: {error}"))
    print(f"\nкниг: {len(books)}, суммарно {total_mb:.1f} МБ")
    if bad:
        print("проблемы:")
        for name, reason in bad:
            print(f"  {name}: {reason}")
        return 1
    print("все книги в порядке")
    return 0


if __name__ == "__main__":
    sys.exit(main())
