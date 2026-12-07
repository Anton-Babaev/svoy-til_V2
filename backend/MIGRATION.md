# Миграция v1 (SQLite) → v2 (PostgreSQL)

v1 — Django-сайт (`svoy_til`, БД `db.sqlite3`). v2 — новый FastAPI-backend на
PostgreSQL 16 (схема в `app/models.py`). Схемы различаются, поэтому переносим
данные через ETL, а не сырым дампом SQL.

## 0. Подготовка

- Остановить v1 (сайт) и v2 (api), чтобы данные не менялись во время переноса.
- Поднять PostgreSQL: `docker compose up -d db`.
- Применить схему v2: `alembic upgrade head` (для dev — `python scripts/init_db.py`).

## 1. Бэкап v1 (обязательно)

```bash
mkdir -p backup
cp db.sqlite3 "backup/db_v1_$(date +%Y%m%d_%H%M%S).sqlite3"
sqlite3 db.sqlite3 "PRAGMA integrity_check;"    # ждём "ok"
sqlite3 db.sqlite3 ".backup 'backup/db_v1.sqlite3'"
```

## 2. Дамп v1

```bash
sqlite3 db.sqlite3 ".dump" > backup/db_v1.sql       # архив/аудит (не грузим в v2 напрямую)
```

Для переноса удобнее CSV по таблицам (через `.mode csv` / `.headers on`) либо
ETL-скрипт (Django ORM читает v1, SQLAlchemy пишет в v2).

## 3. Маппинг v1 → v2

| v1 (Django)          | v2                         | примечание                                        |
|----------------------|----------------------------|---------------------------------------------------|
| `main_news`          | `content_materials`        | `type=NEWS`                                       |
| `main_event`         | `content_materials`        | `type=EVENT`                                      |
| `main_project`       | `content_materials`        | `type=PROJECT`                                    |
| `main_supportmeasure`| `content_materials`        | `type=SUPPORT_MEASURE`                            |
| `main_teammember`    | `content_materials`        | `type=TEAM_MEMBER`                                |
| `main_eventregistration`, `main_contentimage` | после родителя | привязка к новым id                          |
| `members_member`     | не как есть                | PII — см. п.5 (zero-knowledge)                    |

Преобразования типов:

- целочисленный PK → `varchar(36)` + `uuid7()` (или старый id как строка);
- `DateTimeField` (naive) → `timestamptz`, привести к UTC ISO-8601;
- Boolean `0/1` → `true/false`;
- `DecimalField` → `numeric(15,2)`;
- JSON-текст → `json` (колонка `fields` в `content_materials`).

## 4. Перенос

Порядок: родители → дети (`devices` → `content_materials` → approvals/publications/images).

Создать системную запись-владельца для импортированного контента:

```sql
INSERT INTO devices (id, token_hash, name)
VALUES ('00000000-0000-0000-0000-000000000001', '', 'site-import');
```

Рекомендуемый путь: `COPY` в staging-таблицы, затем `INSERT ... SELECT` с маппингом.
Иллюстрация:

```sql
INSERT INTO content_materials
    (id, device_id, type, status, title, body, fields, created_at, updated_at)
SELECT gen_random_uuid(), '00000000-0000-0000-0000-000000000001',
       'NEWS', 'PUBLISHED', title, content, '{}'::json, published_at, published_at
FROM _import_news;
```

## 5. PII (`members_member`) — отдельно

В v2 действует **нулевое разглашение**: сервер хранит только шифрблок (`secrets`),
ключи — на устройстве. Поэтому `inn/ogrn/адреса/телефон` нельзя просто скопировать:
их нужно зашифровать заново на устройстве (AES-256-GCM) по отдельному согласованному
сценарию. Публичные поля (`company_name`, `email`, `membership_category`) переносятся
обычным образом.

## 6. Сверка

```sql
SELECT 'content_materials' t, count(*) FROM content_materials;   -- сравнить с числом строк v1
-- ссылочная целостность (ждём 0):
SELECT count(*) FROM content_materials c
LEFT JOIN devices d ON d.id = c.device_id WHERE d.id IS NULL;
-- выборочное сравнение строк и контрольные суммы по ключевым полям
```

## 7. Включение FK

Если при массовой загрузке FK отключали (`SET session_replication_role = 'replica';`), вернуть:

```sql
SET session_replication_role = 'origin';
```

И провалидировать ограничения, созданные как `NOT VALID` (имена — в `\d <таблица>`):

```sql
ALTER TABLE content_materials VALIDATE CONSTRAINT <имя_fk>;
```

## 8. Финальный бэкап v2

```bash
pg_dump "postgresql://svoytil:svoytil@localhost:5432/svoytil" \
  | gzip > "backup/db_v2_$(date +%Y%m%d_%H%M%S).sql.gz"
```

## Чек-лист

- [ ] бэкап v1 сделан, `integrity_check` = `ok`
- [ ] схема v2 применена (`alembic upgrade head`)
- [ ] создана системная `devices`-запись
- [ ] контент перенесён, счётчики совпали
- [ ] FK включены и провалидированы
- [ ] PII-сценарий (zero-knowledge) согласован
- [ ] бэкап v2 создан и проверен восстановлением
