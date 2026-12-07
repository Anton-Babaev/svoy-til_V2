"""Тесты курсорной синхронизации: изменения + tombstones удалений (B-К3, B-С1)."""
from __future__ import annotations

import uuid

import httpx


async def _create_material(client: httpx.AsyncClient, device_headers: dict[str, str], title: str) -> dict:
    resp = await client.post(
        "/api/v1/content-materials",
        json={"type": "NEWS", "title": title, "body": "текст"},
        headers={**device_headers, "Idempotency-Key": str(uuid.uuid4())},
    )
    assert resp.status_code in (200, 201), resp.text
    return resp.json()


async def _create_event(client: httpx.AsyncClient, device_headers: dict[str, str], title: str) -> dict:
    resp = await client.post(
        "/api/v1/calendar-events",
        json={"type": "EVENT", "title": title, "start_at": "2026-12-10T10:00:00+03:00"},
        headers=device_headers,
    )
    assert resp.status_code in (200, 201), resp.text
    return resp.json()


async def test_sync_initial_full_snapshot(client, device_headers):
    ev = await _create_event(client, device_headers, "Событие из снапшота")
    resp = await client.get("/api/v1/sync", params={"entity": "calendar"}, headers=device_headers)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert any(i.get("id") == ev["id"] and i.get("deleted", False) is False for i in data["items"])
    assert data["next_cursor"] is not None

    # ack курсора
    resp = await client.post(
        "/api/v1/sync/ack",
        json={"entity": "calendar", "cursor": data["next_cursor"]},
        headers=device_headers,
    )
    assert resp.status_code == 200, resp.text


async def test_sync_calendar_tombstone_after_delete(client, device_headers):
    """B-К3: удаление события календаря должно приходить как tombstone {id, deleted: true}."""
    ev = await _create_event(client, device_headers, "Будет удалено")

    # курсор до удаления
    resp = await client.get("/api/v1/sync", params={"entity": "calendar"}, headers=device_headers)
    cursor = resp.json()["next_cursor"]
    assert cursor is not None

    resp = await client.delete(f"/api/v1/calendar-events/{ev['id']}", headers=device_headers)
    assert resp.status_code == 204

    resp = await client.get(
        "/api/v1/sync", params={"entity": "calendar", "cursor": cursor}, headers=device_headers
    )
    assert resp.status_code == 200, resp.text
    items = resp.json()["items"]
    tombs = [i for i in items if i.get("id") == ev["id"]]
    assert tombs, f"ожидался tombstone для {ev['id']}, items={items}"
    assert tombs[0]["deleted"] is True
    assert "deleted_at" in tombs[0]
    new_cursor = resp.json()["next_cursor"]

    # ack фиксирует курсор; следующий sync с этим курсором tombstone уже не отдаёт
    resp = await client.post(
        "/api/v1/sync/ack",
        json={"entity": "calendar", "cursor": new_cursor},
        headers=device_headers,
    )
    assert resp.status_code == 200
    resp = await client.get(
        "/api/v1/sync", params={"entity": "calendar", "cursor": new_cursor}, headers=device_headers
    )
    assert not any(i.get("id") == ev["id"] for i in resp.json()["items"])


async def test_sync_content_tombstone_after_delete(client, device_headers):
    """B-С1: жёстко удалённый контент должен приходить как tombstone."""
    mat = await _create_material(client, device_headers, "Будет удалён")

    resp = await client.get("/api/v1/sync", params={"entity": "content"}, headers=device_headers)
    cursor = resp.json()["next_cursor"]

    resp = await client.delete(f"/api/v1/content-materials/{mat['id']}", headers=device_headers)
    assert resp.status_code == 204

    resp = await client.get(
        "/api/v1/sync", params={"entity": "content", "cursor": cursor}, headers=device_headers
    )
    assert resp.status_code == 200, resp.text
    items = resp.json()["items"]
    tombs = [i for i in items if i.get("id") == mat["id"]]
    assert tombs, f"ожидался tombstone для {mat['id']}, items={items}"
    assert tombs[0]["deleted"] is True

    # повторный delete → 404, но tombstone не дублируется бесконтрольно
    resp = await client.delete(f"/api/v1/content-materials/{mat['id']}", headers=device_headers)
    assert resp.status_code == 404


async def test_sync_memory_only_new_entries(client, device_headers):
    resp = await client.get("/api/v1/sync", params={"entity": "memory"}, headers=device_headers)
    assert resp.status_code == 200, resp.text
    assert resp.json()["items"] == []


async def test_sync_rejects_unknown_entity(client, device_headers):
    resp = await client.get("/api/v1/sync", params={"entity": "contacts"}, headers=device_headers)
    assert resp.status_code == 422
