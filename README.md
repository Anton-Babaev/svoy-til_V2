# «Свой тыл» — версия 2 (сборка с нуля)

Сборка приложения «Свой тыл» v2 с нуля по пакету документации `../Документация Свой Тыл/`,
с учётом опыта v1 (оценка 8 специалистов). Django-сайт (`svoy_til`) **не трогаем** — новый
backend интегрируется с ним по его существующему API-контракту.

## 1. Решения (принято PM, с обоснованием)

| Область | Решение | Почему (опираясь на опыт v1) |
|---|---|---|
| Backend | Python 3.12 + FastAPI + PostgreSQL 16 + SQLAlchemy 2.0 **async** + Alembic | В v1 Python-ядро — сильнейшая часть (вердикт специалистов: «оставить»). Переиспользуем паттерны DeepSeek tool-use, коннекторы, идемпотентность — но чисто и async |
| СУБД | PostgreSQL 16 (НЕ SQLite) | v1 использовал SQLite в проде — главный долг данных |
| Поиск | PostgreSQL tsvector + GIN (русский словарь) | v1 — только `ILIKE %…%` без FTS |
| Android | Kotlin + Compose (M3) + MVVM/MVI + Hilt + Room + Navigation + DataStore + WorkManager | v1 был однослойным: без ViewModel/DI/offline-first |
| Wake word | **Vosk** small-ru (офлайн) | В v1 уже работает и проверен; Porcupine из доков — опция, не обязателен |
| Шифрование | **Нулевое разглашение**: AES-256-GCM на устройстве, Keystore, сервер хранит только шифрблок | v1 шифровал Fernet на сервере (сервер мог читать) |
| Дистрибуция APK | SHA-256 + подпись v2/v3, cert pinning | v1: SHA-256 был, но без pinning и подписи |
| CI/CD | GitHub Actions (lint + тесты + сборка APK + Docker + Trivy) | v1: только `.example` |
| Наблюдаемость | structlog (JSON) + Prometheus + Sentry + трассировка | v1: отсутствовала |
| Сайт | Django (НЕ трогаем) | решение заказчика; интеграция через его `/api/*` |

## 2. Уроки v1 → что исправляем в v2

1. **Данные:** `owner/device_id` на ВСЕХ таблицах; FTS; пагинация; серверные дефолты; бэкапы.
2. **Безопасность:** все эндпоинты за авторизацией (в v1 `/assistant/tts` и `/speech/transcribe` были открыты и жгли платные API); zero-knowledge; cert pinning; rate-limit через shared-бэкенд (не in-memory); CORS без `*`.
3. **Архитектура:** routers тонкие → services (домен) → порты/адаптеры; без god-object; единый контракт агент↔сайт (Pydantic-схемы, не Markdown в 4 местах).
4. **Android:** MVVM + ViewModel + Hilt + Room (offline-first) + Navigation; единый primary `#4355B9`; рабочая тёмная тема; accessibility (48dp, TalkBack, live region); `strings.xml`; R8; тесты.
5. **DevOps:** реальный CI/CD; алерты; проверяемые бэкапы; окружения dev/staging/prod.
6. **QA:** Android-тесты с нуля; контрактные/E2E; покрытие голосового пути.

## 3. Структура

```
Свой-тыл версия 2/
├── backend/        # FastAPI (agent-сервер v2)
│   ├── app/
│   │   ├── routers/      # транспорт (тонкие)
│   │   ├── services/     # домен + адаптеры (llm, site, social, agent, crypto)
│   │   ├── models.py  schemas.py  config.py  database.py  deps.py  security.py
│   │   └── main.py
│   ├── alembic/          # миграции
│   ├── tests/
│   ├── docker-compose.yml
│   └── requirements.txt
├── android/        # Android-клиент v2 (Gradle + Compose)
├── deploy/         # CI/CD, nginx, systemd, observability
└── README.md
```

## 4. Модули backend (из 03-Backend.md)

`auth · health · content (5 типов + approval + publication) · calendar (4 типа) · contacts ·
secrets (zero-knowledge) · documents (zero-knowledge) · assistant (DeepSeek tool-use + memory) ·
memory · search (FTS) · sync (курсоры) · updates (APK)`

## 5. Контракт сайт ↔ backend (не трогаем, только клиент)

`POST /api/news/publish/`, `GET /api/events/list/`, `POST /api/events/`, `/api/projects/`,
`/api/support-measures/`, `/api/team/` — авторизация `Authorization: Bearer <SITE_API_KEY>`.
Единственный источник правды в v2 — Pydantic-схемы в `backend/app/services/site.py` + `schemas.py`
(см. `docs/contract.md` из v1).

## 5.1 Контракт Android ↔ backend (важно)

Единственный источник правды — **`backend/openapi.json`** (экспортируется из работающего приложения).
Android-клиент обязан следовать ему, а не черновику `04-API-Спецификация.md` (тот описывает более
полный идеал; фактический backend реализовал прагматичный контракт: контакты — zero-knowledge
backup `/contacts/backup`, устройства — через `/auth/me` + `/auth/rotate`, согласование/публикация —
как под-действия `/content-materials/{id}/approve|publish|retry`, диалог — под `/assistant/…`).

> **Wire-формат полей — snake_case** (`device_id`, `next_cursor`, `apk_sha256`), а не camelCase из
> `00-Контекст` §5 (отклонение задокументировано). Android-клиент маппит их в camelCase через
> `@SerialName` в DTO.

## 6. Roadmap v2

> Актуальный план исправлений и прогресс — в **`ПЛАН_исправлений.md`** (та же папка).
> Открытые баги, порядок починки (Э1–Э6) и таблица прогресса фиксируются там.
> История решений — в `ЖУРНАЛ_БАГОВ_И_РЕШЕНИЙ.md`.

- **I1 ✅** — каркас + backend-фундамент (auth, content, calendar) + Android-скелет.
- **I2 ✅** — secrets/documents (zero-knowledge) + assistant (DeepSeek tool-use) + memory + search (FTS) + sync.
- **I3 ✅** — публикация: site + VK; SpeechKit STT/TTS; OK/MAX — заглушки; MinIO — локальный `uploads/`.
- **I4 ✅** — тесты (44), CI/CD в `.github/workflows/ci.yml`, observability `/metrics`; бэкапы/развёртывание — в `deploy/README.md`.
- **I5 ✅** — rate-limit, constant-time, zero-knowledge, владение данными (см. `backend/SECURITY.md`).

### Git

Репозиторий: `https://github.com/Anton-Babaev/svoy-til_V2` (ветка `main`).
Секреты (`.env`, `*.local.md`) не коммитятся (см. `.gitignore`).

### Как запустить

```bash
cd "Свой-тыл версия 2/backend"
pip install -r requirements.txt
cp .env.example .env      # заполнить ключи
python -m pytest -q       # 44 теста
uvicorn app.main:app --reload   # http://127.0.0.1:8000/docs
```
