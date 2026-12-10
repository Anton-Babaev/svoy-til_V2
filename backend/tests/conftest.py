"""Общие фикстуры тестового окружения backend «Свой тыл» v2.

ВАЖНО: переменные окружения переопределяются ДО импорта `app`, чтобы
`app.config.settings` и `app.database` создались с тестовыми значениями
(sqlite+aiosqlite in-memory вместо PostgreSQL и тестовый код регистрации).
"""

from __future__ import annotations

import os
from collections.abc import AsyncIterator

# --- 1. Окружение — до импорта app ---
os.environ["DATABASE_URL"] = "sqlite+aiosqlite:///:memory:"
os.environ["REGISTRATION_CODE"] = "test-registration-code"

import httpx  # noqa: E402
import pytest  # noqa: E402
import pytest_asyncio  # noqa: E402
from sqlalchemy.ext.asyncio import (  # noqa: E402
    AsyncSession,
    async_sessionmaker,
    create_async_engine,
)
from sqlalchemy.pool import StaticPool  # noqa: E402

import app.models  # noqa: E402, F401  # регистрирует таблицы в Base.metadata
from app.database import Base, get_db  # noqa: E402
from app.main import app as fastapi_app  # noqa: E402

# Общий in-memory движок: StaticPool держит единственное соединение, поэтому
# ":memory:" разделяется между всеми операциями теста и не «рассыпается»
# по отдельным коннектам пула.
_test_engine = create_async_engine(
    "sqlite+aiosqlite:///:memory:",
    connect_args={"check_same_thread": False},
    poolclass=StaticPool,
)
_TestSession = async_sessionmaker(_test_engine, expire_on_commit=False, class_=AsyncSession)


@pytest.fixture
def registration_code() -> str:
    """Тестовый код регистрации (совпадает с REGISTRATION_CODE окружения)."""
    return "test-registration-code"


@pytest.fixture
def device_name() -> str:
    """Имя тестового устройства."""
    return "qa-test-device"


@pytest.fixture(autouse=True)
def _reset_rate_limiters():
    """Сбрасывает in-memory rate-limitеры перед каждым тестом (изоляция тестов)."""
    from app.rate_limit import command_limiter, diagnostics_limiter, register_limiter, speech_limiter

    register_limiter.reset()
    command_limiter.reset()
    speech_limiter.reset()
    diagnostics_limiter.reset()
    yield
    register_limiter.reset()
    command_limiter.reset()
    speech_limiter.reset()
    diagnostics_limiter.reset()


@pytest_asyncio.fixture
async def db_session() -> AsyncIterator[AsyncSession]:
    """Создаёт схему БД, отдаёт сессию на тест и удаляет схему после."""
    async with _test_engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    async with _TestSession() as session:
        yield session
    async with _test_engine.begin() as conn:
        await conn.run_sync(Base.metadata.drop_all)


@pytest_asyncio.fixture
async def client(db_session: AsyncSession) -> AsyncIterator[httpx.AsyncClient]:
    """HTTP-клиент поверх ASGI-приложения (без реальной сети)."""

    async def override_get_db() -> AsyncIterator[AsyncSession]:
        yield db_session

    fastapi_app.dependency_overrides[get_db] = override_get_db
    transport = httpx.ASGITransport(app=fastapi_app)
    async with httpx.AsyncClient(transport=transport, base_url="http://testserver") as c:
        yield c
    fastapi_app.dependency_overrides.clear()


@pytest_asyncio.fixture
async def device_token(
    client: httpx.AsyncClient,
    registration_code: str,
    device_name: str,
) -> str:
    """Регистрирует устройство через /auth/register и возвращает token."""
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": device_name, "registration_code": registration_code},
    )
    assert resp.status_code in (200, 201), resp.text
    data = resp.json()
    assert data.get("device_id"), "register должен вернуть device_id"
    assert data.get("token"), "register должен вернуть token"
    return data["token"]


@pytest_asyncio.fixture
async def device_headers(device_token: str) -> dict[str, str]:
    """Bearer-заголовки авторизованного устройства."""
    return {"Authorization": f"Bearer {device_token}"}
