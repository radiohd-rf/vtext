"""Статистика по собранной базе авторов.

Запуск:
    python tools/authors/inspect_db.py [путь к authors.db]
"""

from __future__ import annotations

import sqlite3
import sys
from collections import Counter
from pathlib import Path

DEFAULT = Path(__file__).resolve().parent / "out" / "authors.db"


def main() -> int:
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT
    if not path.is_file():
        print(f"нет файла {path}")
        return 1

    connection = sqlite3.connect(path)
    connection.row_factory = sqlite3.Row

    authors = connection.execute("SELECT COUNT(*) AS c FROM authors").fetchone()["c"]
    works = connection.execute("SELECT COUNT(*) AS c FROM works").fetchone()["c"]
    with_summary = connection.execute(
        "SELECT COUNT(*) AS c FROM authors WHERE length(summary) > 80"
    ).fetchone()["c"]
    with_image = connection.execute(
        "SELECT COUNT(*) AS c FROM authors WHERE image <> ''"
    ).fetchone()["c"]
    with_wiki = connection.execute(
        "SELECT COUNT(*) AS c FROM authors WHERE ruwiki <> ''"
    ).fetchone()["c"]
    works_with_year = connection.execute(
        "SELECT COUNT(*) AS c FROM works WHERE year IS NOT NULL"
    ).fetchone()["c"]
    works_with_desc = connection.execute(
        "SELECT COUNT(*) AS c FROM works WHERE description <> ''"
    ).fetchone()["c"]
    authors_with_works = connection.execute(
        "SELECT COUNT(DISTINCT author) AS c FROM works"
    ).fetchone()["c"]

    print(f"файл: {path} ({path.stat().st_size / 1e6:.1f} МБ)")
    print(f"авторов: {authors}")
    print(f"  со статьёй (>80 знаков): {with_summary} ({with_summary * 100 / max(authors, 1):.0f}%)")
    print(f"  со ссылкой на руВики:    {with_wiki}")
    print(f"  с портретом:             {with_image}")
    print(f"  с произведениями:        {authors_with_works} ({authors_with_works * 100 / max(authors, 1):.0f}%)")
    print(f"произведений: {works}")
    print(f"  с датой издания: {works_with_year} ({works_with_year * 100 / max(works, 1):.0f}%)")
    print(f"  с описанием:     {works_with_desc} ({works_with_desc * 100 / max(works, 1):.0f}%)")

    pd = connection.execute(
        "SELECT pd, COUNT(*) AS c FROM authors GROUP BY pd ORDER BY c DESC"
    ).fetchall()
    print("общественное достояние:")
    for row in pd:
        print(f"  {row['pd']}: {row['c']}")

    print("авторы по десятилетиям смерти:")
    rows = connection.execute(
        "SELECT (death / 10) * 10 AS decade, COUNT(*) AS c FROM authors "
        "WHERE death IS NOT NULL GROUP BY decade ORDER BY decade"
    ).fetchall()
    for row in rows:
        print(f"  {row['decade']}–{row['decade'] + 9}: {row['c']}")

    print("топ-10 авторов по числу произведений в базе:")
    rows = connection.execute(
        "SELECT a.name, COUNT(*) AS c FROM works w JOIN authors a ON a.qid = w.author "
        "GROUP BY w.author ORDER BY c DESC LIMIT 10"
    ).fetchall()
    for row in rows:
        print(f"  {row['c']:3}  {row['name']}")

    print("проверка поиска FTS:")
    for query in ("Пушкин", "Толстой", "Достоевский"):
        found = connection.execute(
            "SELECT COUNT(*) AS c FROM authors_fts WHERE authors_fts MATCH ?", (query,)
        ).fetchone()["c"]
        print(f"  «{query}»: {found}")

    genres = Counter(
        row["genre"]
        for row in connection.execute("SELECT genre FROM works WHERE genre <> ''")
    )
    print("жанры (топ-5):")
    for name, count in genres.most_common(5):
        print(f"  {count:4}  {name}")

    connection.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
