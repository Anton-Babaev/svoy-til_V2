# Развёртывание «Свой тыл» v2 backend на VPS

Инструкция для продакшн-деплоя backend (FastAPI + PostgreSQL 16) на Ubuntu VPS.
Согласовано с `../Документация Свой Тыл/09-DevOps.md` (разделы 2, 5, 6, 7, 8, 9).
Домен в примерах — `api.svoy-til.ru`; замените на свой.

## 0. Что нужно заранее

- VPS Ubuntu 24.04 (1–2 vCPU / 2 ГБ RAM / 20–40 ГБ SSD; для наблюдаемости — больше).
- Домен/поддомен с A-записью на IP сервера.
- Заполненный `.env` (см. `.env.example`): `DATABASE_URL`, `DEEPSEEK_API_KEY`,
  `SITE_API_URL`/`SITE_API_KEY`, `REGISTRATION_CODE`, `APK_URL`/`APK_SHA256`.

> `.env` — **вне VCS**. Копируйте его на сервер отдельно (`scp`), не коммитьте.

## 1. Базовая настройка сервера (безопасность)

```bash
sudo apt update && sudo apt upgrade -y
sudo apt install -y ufw fail2ban unattended-upgrades

# Файрвол: наружу только SSH, HTTP, HTTPS (09-DevOps, раздел 9)
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable

# SSH только по ключу (в /etc/ssh/sshd_config):
#   PasswordAuthentication no
#   PermitRootLogin no
sudo systemctl reload ssh

# Автообновления безопасности
sudo dpkg-reconfigure -plow unattended-upgrades
```

## 2. Вариант А — Docker Compose (рекомендуется)

```bash
sudo apt install -y docker.io docker-compose-v2

# Кладём backend в /opt/svoytil-v2 (вместе с .env и Dockerfile)
sudo mkdir -p /opt/svoytil-v2
cd /opt/svoytil-v2
docker compose up -d --build

# Первый запуск — миграции схемы (когда появится alembic/):
docker compose exec api alembic upgrade head
```

Проверка: `curl http://127.0.0.1:8000/health` → `{"status":"ok"}` (и `/metrics` для Prometheus).

> **Важно:** `Dockerfile` уже задаёт `ENTRYPOINT uvicorn ...`. Строку `command:` в
> `docker-compose.yml` нужно удалить, иначе аргументы задвоятся. Либо оставить `command:`
> и убрать `ENTRYPOINT` из Dockerfile — выберите один источник истины.

## 3. Вариант Б — systemd (без Docker)

```bash
sudo apt install -y python3.12-venv postgresql nginx certbot python3-certbot-nginx

# PostgreSQL: пользователь и БД
sudo -u postgres createuser agent --pwprompt
sudo -u postgres createdb -O agent svoytil

# Пользователь и venv
sudo useradd -r -m -d /opt/svoytil-v2 agent
sudo mkdir -p /opt/svoytil-v2/data && sudo chown agent:agent /opt/svoytil-v2/data
cd /opt/svoytil-v2
sudo -u agent python3 -m venv .venv
sudo -u agent .venv/bin/pip install -r requirements.txt

# Юнит
sudo cp deploy/agent.service /etc/systemd/system/svoytil.service
sudo systemctl daemon-reload
sudo systemctl enable --now svoytil
```

## 4. nginx + TLS (Let's Encrypt)

```bash
sudo cp deploy/nginx.conf /etc/nginx/sites-available/svoytil
sudo ln -s /etc/nginx/sites-available/svoytil /etc/nginx/sites-enabled/svoytil

# Выпустить сертификат (он же настроит редирект и HTTPS):
sudo certbot --nginx -d api.svoy-til.ru

sudo systemctl reload nginx
```

Проверка после деплоя:

- `https://api.svoy-til.ru/health` → 200.
- `curl -I https://api.svoy-til.ru/` — есть `Strict-Transport-Security`, TLS 1.2/1.3.
- Регистрация устройства по `REGISTRATION_CODE` (см. API-спецификацию).

## 5. Бэкапы PostgreSQL (pg_dump + WAL)

Согласовано с 09-DevOps.md, раздел 8 и 05-Модель-данных.md, раздел 9.
RPO ≤ 5 мин (WAL), RTO ≤ 1 ч (полный снапшот + накат WAL).

### 5.1 Логический дамп — ежедневно (cron)

```bash
# Docker:
0 30 * * * cd /opt/svoytil-v2 && docker compose exec -T db pg_dump -U svoytil -Fc svoytil | age -r <PUBKEY> > "/var/backups/svoytil-$(date +\%F).dump.age"

# systemd (пользователь postgres):
0 30 * * * pg_dump -U agent -Fc svoytil | age -r <PUBKEY> > "/var/backups/svoytil-$(date +\%F).dump.age"
```

### 5.2 WAL-архивирование / PITR

Включите в `postgresql.conf` (или в compose-сервисе `db`):

```ini
wal_level = replica
archive_mode = on
archive_command = 'test ! -f /wal_archive/%f && cp %p /wal_archive/%f'
```

Полный снапшот — еженедельно: `pg_basebackup -D /var/backups/base-$(date +%F) -X stream -Ft -z`.

### 5.3 Восстановление и проверка

- Полный снапшот → накат WAL до целевого момента (PITR) → `pg_restore` для точечного отката.
- Еженедельный тест «восстановление → проверка целостности → сверка» (09-DevOps, раздел 8.4).
- Бэкапы шифруются (`age`/KMS), копии — off-site; хранить ≥ 30 дней (WAL ≥ 7 дней).

## 6. Ротация секретов

Схема перекрытия без простоя (08-Безопасность.md, раздел 5.2; 09-DevOps, раздел 2.3):

1. Добавьте новый ключ рядом со старым (например `DEEPSEEK_API_KEY_V2` или второй `secret`).
2. Перезапустите сервис (`docker compose up -d` / `systemctl restart svoytil`), убедитесь в работе.
3. Перекрытие 24–72 ч → отзовите/удалите старый ключ.

Что ротировать:

| Секрет | Где | Примечание |
|---|---|---|
| `DEEPSEEK_API_KEY` | `.env` | через кабинет DeepSeek |
| `SITE_API_KEY` | `.env` | вместе с сайтом |
| `REGISTRATION_CODE` | `.env` | одноразовый; после регистрации — сменить/обнулить |
| Пароль PostgreSQL | `DATABASE_URL`/compose | `ALTER ROLE ... PASSWORD` + обновить `.env` |
| TLS-ключ | Let's Encrypt | авто-продление; cert pin в APK — через обновление клиента |

## 7. Наблюдаемость

Backend уже отдаёт **`/metrics`** (Prometheus) и JSON-логи (structlog).

- **Prometheus** — скрейпит `127.0.0.1:8000/metrics` (не публикуйте `/metrics` наружу, см. nginx.conf).
  `prometheus.yml`:
  ```yaml
  scrape_configs:
    - job_name: svoytil
      static_configs:
        - targets: ["127.0.0.1:8000"]
  ```
- **Grafana** — дашборды RED/USE; алерты через Alertmanager (пороги и SLO — 09-DevOps, раздел 7.4).
- **Loki** — сбор JSON-логов structlog (поля `service`, `traceId`). Через Docker-плагин
  `grafana/loki-driver` или Promtail; в Grafana — связка «алерт → лог → трасса» по `traceId`.
- **Sentry** — опционально: добавьте SDK (`sentry-sdk`) в `app/main.py` и переменную
  `SENTRY_DSN` в `.env` для сбора ошибок с трассировками.

Минимальные алерты: 5xx > 0,5% за 5 мин, p95 латентность > 500 мс, диск < 15%, очередь растёт.

## 8. Полезные команды

```bash
# Логи (Docker)
docker compose logs -f api
# Логи (systemd)
journalctl -u svoytil -f

# Перезапуск после обновления образа (rolling, без пересоздания БД)
docker compose up -d --no-deps api
```
