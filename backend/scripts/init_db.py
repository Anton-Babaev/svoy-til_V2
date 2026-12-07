"""Локальная инициализация БД без миграций.

Создаёт все таблицы через Base.metadata.create_all — для быстрого старта
в разработке (без `alembic`). URL берётся из app.config.settings
(переменная DATABASE_URL или файл .env).

Использование (из корня backend/):

    python scripts/init_db.py

Быстрый старт без Postgres — в .env задайте:

    DATABASE_URL=sqlite+aiosqlite:///./svoytil.db
"""

from __future__ import annotations

import asyncio
import sys
from pathlib import Path

from sqlalchemy import inspect

# Чтобы `import app` работал при запуске из любой директории.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.database import Base, engine  # noqa: E402
import app.models  # noqa: E402,F401  # регистрирует все таблицы в Base.metadata


async def init_db() -> None:
    async with engine.begin() as conn:
        # create_all идемпотентен: существующие таблицы не пересоздаёт.
        await conn.run_sync(Base.metadata.create_all)

    async with engine.connect() as conn:
        tables = await conn.run_sync(
            lambda sync_conn: inspect(sync_conn).get_table_names()
        )

    await engine.dispose()

    print(f"Готово. Движок: {engine.url.drivername}")
    print(f"Таблиц создано/существует: {len(tables)}")
    for name in sorted(tables):
        print(f"  - {name}")


if __name__ == "__main__":
    asyncio.run(init_db())
