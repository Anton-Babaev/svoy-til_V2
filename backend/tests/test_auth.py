"""Тесты auth: регистрация устройства (верный/неверный код) и /auth/me."""

from __future__ import annotations

import httpx


async def test_register_wrong_code(client: httpx.AsyncClient) -> None:
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "intruder", "registration_code": "wrong-code"},
    )
    assert resp.status_code in (401, 403), resp.text


async def test_register_success(client: httpx.AsyncClient, registration_code: str) -> None:
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "device-1", "registration_code": registration_code},
    )
    assert resp.status_code in (200, 201), resp.text
    data = resp.json()
    assert data.get("device_id"), "register должен вернуть device_id"
    assert data.get("token"), "register должен вернуть token"
    # токен не должен совпадать с идентификатором устройства
    assert data["token"] != data["device_id"]


async def test_me_with_token(
    client: httpx.AsyncClient, device_token: str, device_name: str
) -> None:
    resp = await client.get(
        "/api/v1/auth/me",
        headers={"Authorization": f"Bearer {device_token}"},
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data.get("id") or data.get("device_id")
    if "name" in data:
        assert data["name"] == device_name


async def test_me_without_token(client: httpx.AsyncClient) -> None:
    resp = await client.get("/api/v1/auth/me")
    assert resp.status_code == 401


async def test_me_with_invalid_token(client: httpx.AsyncClient) -> None:
    resp = await client.get(
        "/api/v1/auth/me",
        headers={"Authorization": "Bearer not-a-real-token"},
    )
    assert resp.status_code == 401
