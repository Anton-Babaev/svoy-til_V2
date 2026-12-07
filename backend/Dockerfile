# syntax=docker/dockerfile:1

# «Свой тыл» v2 — backend (FastAPI + uvicorn).
# Multi-stage: сборка зависимостей в venv -> минимальный runtime без сборочного инструментария.
# Согласовано с 09-DevOps.md, раздел 4: не-root (UID 10001), healthcheck, минимальный образ.

# ---------- Stage 1: builder (установка зависимостей) ----------
FROM python:3.12-slim AS builder

ENV PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /build

# Сборочные инструменты — страховка для пакетов без готовых manylinux-колёс.
RUN apt-get update \
    && apt-get install -y --no-install-recommends build-essential \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt ./
RUN python -m venv /opt/venv \
    && /opt/venv/bin/pip install --upgrade pip \
    && /opt/venv/bin/pip install -r requirements.txt

# ---------- Stage 2: runtime ----------
FROM python:3.12-slim AS runtime

# Непривилегированный пользователь (UID 10001 — как в docker-compose/docs, раздел 4).
RUN groupadd --gid 10001 app \
    && useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin app

ENV PATH="/opt/venv/bin:$PATH" \
    PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1

WORKDIR /app

# Зависимости из builder + исходники приложения.
COPY --from=builder /opt/venv /opt/venv
COPY --chown=10001:10001 app ./app

USER 10001:10001

EXPOSE 8000

# Liveness — тот же /health, что отдаёт FastAPI (router health).
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=3 \
    CMD ["python", "-c", "import urllib.request,sys; r=urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3); sys.exit(0 if r.status==200 else 1)"]

# Внимание: ENTRYPOINT дублирует `command:` из docker-compose.yml. При запуске через compose
# строка `command:` должна быть удалена, иначе uvicorn получит аргументы дважды и упадёт.
ENTRYPOINT ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
