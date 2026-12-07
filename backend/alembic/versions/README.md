# Миграции Alembic

В этой папке хранятся файлы ревизий (`<revision>_*.py`), которые генерирует Alembic.
**Первую ревизию вручную не пишем** — она создаётся автоматически из моделей
(`app/models.py`) командой `revision --autogenerate`.

## Запуск (из корня `backend/`)

1. Поднимите PostgreSQL (или задайте SQLite для быстрого старта):

   ```bash
   # вариант A — Postgres (docker-compose в корне backend/)
   docker compose up -d db

   # вариант B — быстрый локальный запуск без Postgres
   # в .env:  DATABASE_URL=sqlite+aiosqlite:///./svoytil.db
   ```

2. Сгенерируйте первую ревизию автоматически из моделей:

   ```bash
   alembic revision --autogenerate -m "initial"
   ```

3. Проверьте созданный файл в `alembic/versions/` (имена таблиц, типы, FK).

4. Примените миграцию:

   ```bash
   alembic upgrade head
   ```

## Полезные команды

```bash
alembic history                 # список ревизий
alembic current                 # текущая ревизия БД
alembic upgrade head            # применить всё
alembic downgrade -1            # откатить на одну ревизию
alembic upgrade head --sql      # показать SQL без выполнения (offline)
```

## Примечания

- URL БД берётся из `app.config.settings.database_url` (`.env` / `DATABASE_URL`),
  поддерживаются `postgresql+asyncpg` и `sqlite+aiosqlite`.
- После изменения моделей создавайте новую ревизию: `alembic revision --autogenerate -m "<что изменилось>"`.
