"""Выкладка собранных книг в папку Яндекс.Диска.

Копирует EPUB из `out/`, каталог и тексты лицензий в локальную папку
синхронизации (по умолчанию `D:\\YandexDisk\\vtext\\books`).

Запуск:
    python tools/books/make_release.py [--target "D:\\YandexDisk\\vtext\\books"]
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "out"
DEFAULT_TARGET = Path(r"D:\YandexDisk\vtext\books")

README = """Библиотека vtext: школьная программа
=====================================

Здесь лежат книги из школьной программы по литературе, которые находятся
в общественном достоянии. Их можно свободно скачивать, читать и слушать,
в том числе добавлять в приложение vtext как облачную библиотеку.

Источник текстов — Викитека (ru.wikisource.org), свободная библиотека.
Тексты произведений находятся в общественном достоянии: авторы умерли
более 70 лет назад (с учётом поправок ГК РФ).

Проверка прав: у каждого произведения указан автор и год смерти; тексты
взяты со страниц Викитеки, помеченных шаблонами PD-old/PD-Russia.

Как добавить в приложение:
  Настройки → Облачные библиотеки → Добавить библиотеку → вставить ссылку
  на эту папку Яндекс.Диска.

Состав и ссылки на источники — в файле catalog.json.

Формат: EPUB 3, обложек нет, оформление минимальное (текст и стихи).
"""

LICENSE = """Условия использования
=====================

1. Тексты произведений — общественное достояние (public domain).
   Авторы умерли более 70 лет назад; для репрессированных срок считается
   от года реабилитации, для посмертных публикаций — от года публикации.

2. Оформление страниц Викитеки распространяется на условиях
   Creative Commons Attribution-ShareAlike 3.0/4.0. При переиспользовании
   текста оформления указывайте источник: https://ru.wikisource.org

3. Сборка (разбиение на главы, EPUB) выполнена для приложения vtext
   и может использоваться свободно вместе с текстами.

4. Изображения и обложки не включены. Если в будущем появятся обложки,
   у них будет отдельная лицензия.

Источники: Викитека, https://ru.wikisource.org
"""


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--target", default=str(DEFAULT_TARGET))
    parser.add_argument("--zip", action="store_true", help="собрать school-library.zip")
    args = parser.parse_args()

    target = Path(args.target)
    if not OUT.is_dir():
        print(f"нет папки {OUT} — сначала соберите книги")
        return 1
    books = sorted(OUT.glob("*.epub"))
    if not books:
        print("в out нет EPUB")
        return 1

    target.mkdir(parents=True, exist_ok=True)
    copied = 0
    for book in books:
        destination = target / book.name
        shutil.copy2(book, destination)
        copied += 1

    catalog = OUT / "catalog.json"
    if catalog.is_file():
        shutil.copy2(catalog, target / "catalog.json")

    # .md, а не .txt: приложение не должно импортировать текст лицензии как книгу.
    (target / "README.md").write_text(README, encoding="utf-8")
    (target / "LICENSE-DATA.md").write_text(LICENSE, encoding="utf-8")

    if args.zip:
        archive = target / "school-library"
        shutil.make_archive(str(archive), "zip", target)
        print(f"архив: {archive}.zip")

    total_mb = sum(book.stat().st_size for book in books) / (1024 * 1024)
    print(f"книг: {copied}, суммарно {total_mb:.1f} МБ → {target}")
    if catalog.is_file():
        entries = json.loads(catalog.read_text(encoding="utf-8"))
        print(f"в каталоге: {len(entries)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
