"""Тесты материалов контента: создание DRAFT, согласование (approve/reject).

Полный путь согласования: создать черновик (DRAFT) → перевести на согласование
(PATCH {"submit": true} → ON_APPROVAL) → принять решение (APPROVE/REJECT).
Повторное решение по уже согласованному материалу возвращает 409 (optimistic-lock).
"""

from __future__ import annotations

import uuid

import httpx


async def _create_material(
    client: httpx.AsyncClient, device_headers: dict[str, str], title: str = "Тестовая новость"
) -> dict:
    resp = await client.post(
        "/api/v1/content-materials",
        json={
            "type": "NEWS",
            "title": title,
            "preview": "Анонс",
            "body": "Полный текст",
            "fields": {},
            "platforms": ["SITE", "VK"],
        },
        headers={**device_headers, "Idempotency-Key": str(uuid.uuid4())},
    )
    assert resp.status_code in (200, 201), resp.text
    return resp.json()


async def _submit_material(
    client: httpx.AsyncClient, device_headers: dict[str, str], material_id: str
) -> None:
    """Переводит DRAFT → ON_APPROVAL через PATCH {"submit": true}."""
    resp = await client.patch(
        f"/api/v1/content-materials/{material_id}",
        json={"submit": True},
        headers=device_headers,
    )
    assert resp.status_code == 200, resp.text
    assert resp.json()["status"] == "ON_APPROVAL"


async def test_create_material_is_draft(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    material = await _create_material(client, device_headers)
    assert material["status"] == "DRAFT"
    assert material["type"] == "NEWS"
    assert material["title"] == "Тестовая новость"


async def test_list_materials(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    created = await _create_material(client, device_headers, title="Для списка")
    resp = await client.get("/api/v1/content-materials", headers=device_headers)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    items = data if isinstance(data, list) else data.get("items", [])
    assert created["id"] in {item["id"] for item in items}


async def test_approve_material(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    material = await _create_material(client, device_headers, title="На согласование")
    await _submit_material(client, device_headers, material["id"])

    resp = await client.post(
        f"/api/v1/content-materials/{material['id']}/approve",
        json={"decision": "APPROVE"},
        headers=device_headers,
    )
    assert resp.status_code in (200, 202), resp.text
    assert resp.json()["material"]["status"] == "APPROVED"


async def test_approve_twice_conflict(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    material = await _create_material(client, device_headers, title="Двойное согласование")
    await _submit_material(client, device_headers, material["id"])

    url = f"/api/v1/content-materials/{material['id']}/approve"
    first = await client.post(url, json={"decision": "APPROVE"}, headers=device_headers)
    assert first.status_code in (200, 202), first.text

    second = await client.post(url, json={"decision": "APPROVE"}, headers=device_headers)
    assert second.status_code == 409, second.text


async def test_reject_material(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    material = await _create_material(client, device_headers, title="На отклонение")
    await _submit_material(client, device_headers, material["id"])

    resp = await client.post(
        f"/api/v1/content-materials/{material['id']}/approve",
        json={"decision": "REJECT"},
        headers=device_headers,
    )
    assert resp.status_code in (200, 202), resp.text
    assert resp.json()["material"]["status"] == "REJECTED"
