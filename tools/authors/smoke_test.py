"""Проверка готовой базы такими же запросами, какие будет делать приложение.

Запуск:
    python tools/authors/smoke_test.py [путь к authors.db]
"""

from __future__ import annotations

import sqlite3
import sys
import time
from pathlib import Path

DEFAULT = Path(__file__).resolve().parent / "out" / "authors.db"


def timed(connection: sqlite3.Connection, label: str, query: str, params=()):
    started = time.perf_counter()
    rows = connection.execute(query, params).fetchall()
    elapsed = (time.perf_counter() - started) * 1000
    print(f"{label}: {len(rows)} строк, {elapsed:.0f} мс")
    return rows


def main() -> int:
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT
    if not path.is_file():
        print(f"нет файла {path}")
        return 1

    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    connection.row_factory = sqlite3.Row

    # 1. Поиск по фамилии: name_norm, как в приложении (LIKE по подстроке).
    for query in ("пушкин", "толстой", "достоевский", "булгаков"):
        rows = timed(
            connection,
            f"поиск «{query}»",
            "SELECT name, birth, death, pd FROM authors WHERE name_norm LIKE ? "
            "ORDER BY death IS NULL, death LIMIT 5",
            (f"%{query}%",),
        )
        for row in rows[:3]:
            print(f"    {row['name']} ({row['birth']}–{row['death']}, {row['pd']})")

    # 2. Поиск через FTS только по колонке имени (без шума из статей).
    rows = timed(
        connection,
        "FTS по имени «пушкин»",
        "SELECT a.name FROM authors_fts f JOIN authors a ON a.id = f.rowid "
        "WHERE authors_fts MATCH 'name:пушкин' LIMIT 5",
    )
    for row in rows[:3]:
        print(f"    {row['name']}")

    # 3. Карточка Пушкина и его произведения.
    row = connection.execute(
        "SELECT qid, name, length(summary) AS len, image, ruwiki FROM authors "
        "WHERE name_norm LIKE '%александр сергеевич пушкин%' LIMIT 1"
    ).fetchone()
    if row:
        print(f"карточка: {row['name']}, статья {row['len']} знаков, "
              f"портрет {'да' if row['image'] else 'нет'}")
        works = timed(
            connection,
            "произведения автора",
            "SELECT title, year FROM works WHERE author = ? ORDER BY year IS NULL, year",
            (row["qid"],),
        )
        for work in works[:5]:
            print(f"    {work['year'] or '—'}  {work['title']}")

    # 4. Поиск по названию произведения.
    rows = timed(
        connection,
        "поиск по произведениям «онегин»",
        "SELECT w.title, w.year, a.name FROM works w LEFT JOIN authors a ON a.qid = w.author "
        "WHERE w.title_norm LIKE ? ORDER BY w.year IS NULL, w.year LIMIT 5",
        ("%онегин%",),
    )
    for row in rows[:3]:
        print(f"    {row['year'] or '—'}  {row['title']} — {row['name'] or '?'}")

    # 5. Фильтр по общественному достоянию.
    rows = timed(
        connection,
        "авторы в общественном достоянии (счёт)",
        "SELECT COUNT(*) FROM authors WHERE pd = 'pd'",
    )
    print(f"    всего: {rows[0][0]}")

    connection.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
