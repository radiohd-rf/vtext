"""Упаковка готовой базы: manifest.json и LICENSE-DATA.txt.

Берёт out/authors.db и out/authors-db.zip, считает размеры и SHA-256,
пишет рядом манифест для приложения и текст лицензии.

Запуск:
    python tools/authors/package.py [--version 2026-12-07]
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "out"

LICENSE_TEXT = """База российских авторов vtext
================================

Данные собраны из открытых источников:

1. Wikidata — https://www.wikidata.org
   Лицензия: CC0 1.0 (общественное достояние).
   Используются: имена, даты жизни, гражданство, профессии, ссылки,
   изображения, сведения о произведениях и даты публикации.

2. Русская Википедия — https://ru.wikipedia.org
   Лицензия: Creative Commons Attribution-ShareAlike 4.0
   (CC BY-SA 4.0), https://creativecommons.org/licenses/by-sa/4.0/
   Используются: краткие статьи об авторах и произведениях (первые абзацы).

При показе статьи необходимо указывать источник и давать ссылку на статью
Википедии. Поле authors.ruwiki содержит название статьи, из него собирается
ссылка https://ru.wikipedia.org/wiki/<название>.

Сборка базы (подбор, структура, индексы) распространяется на условиях
CC BY-SA 4.0, поскольку включает текст Википедии.

Снимок данных: {built}
Авторов: {authors}
Произведений: {works}
"""


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--version", default=time.strftime("%Y-%m-%d"))
    parser.add_argument("--out", default=str(OUT))
    args = parser.parse_args()

    out_dir = Path(args.out)
    db_path = out_dir / "authors.db"
    zip_path = out_dir / "authors-db.zip"
    if not db_path.is_file() or not zip_path.is_file():
        print(f"нет файлов в {out_dir}: нужны authors.db и authors-db.zip")
        return 1

    connection = sqlite3.connect(db_path)
    authors = connection.execute("SELECT COUNT(*) FROM authors").fetchone()[0]
    works = connection.execute("SELECT COUNT(*) FROM works").fetchone()[0]
    built = connection.execute(
        "SELECT value FROM meta WHERE key = 'built'"
    ).fetchone()
    built = built[0] if built else time.strftime("%Y-%m-%d %H:%M:%S")
    connection.close()

    manifest = {
        "version": args.version,
        "built": built,
        "authors": authors,
        "works": works,
        "zip": {
            "name": zip_path.name,
            "size": zip_path.stat().st_size,
            "sha256": sha256(zip_path),
        },
        "db": {
            "name": db_path.name,
            "size": db_path.stat().st_size,
        },
        "sources": [
            {"name": "Wikidata", "license": "CC0 1.0", "url": "https://www.wikidata.org"},
            {
                "name": "Русская Википедия",
                "license": "CC BY-SA 4.0",
                "url": "https://ru.wikipedia.org",
            },
        ],
        "licenseFile": "LICENSE-DATA.txt",
    }

    manifest_path = out_dir / "manifest.json"
    manifest_path.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8"
    )

    license_path = out_dir / "LICENSE-DATA.txt"
    license_path.write_text(
        LICENSE_TEXT.format(built=built, authors=authors, works=works),
        encoding="utf-8",
    )

    print(f"версия: {args.version}")
    print(f"авторов: {authors}, произведений: {works}")
    print(f"база: {manifest['db']['size'] / 1e6:.1f} МБ")
    print(f"архив: {manifest['zip']['size'] / 1e6:.1f} МБ")
    print(f"sha256: {manifest['zip']['sha256']}")
    print(f"файлы: {manifest_path.name}, {license_path.name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
