"""Тесты календаря: CRUD событий и due/ack (идемпотентность)."""

from __future__ import annotations

import httpx


def _extract_ids(data) -> set[str]:
    items = data if isinstance(data, list) else data.get("items", [])
    return {item["id"] for item in items}


async def _create_event(
    client: httpx.AsyncClient, device_headers: dict[str, str], **overrides
) -> dict:
    payload = {
        "type": "EVENT",
        "title": "Совет фонда",
        "description": "Квартальный совет",
        "start_at": "2030-01-01T09:00:00Z",
        "end_at": "2030-01-01T11:00:00Z",
        "all_day": False,
        "location": "Конференц-зал",
    }
    payload.update(overrides)
    resp = await client.post("/api/v1/calendar-events", json=payload, headers=device_headers)
    assert resp.status_code in (200, 201), resp.text
    return resp.json()


async def test_calendar_crud(client: httpx.AsyncClient, device_headers: dict[str, str]) -> None:
    created = await _create_event(client, device_headers)
    event_id = created["id"]
    assert created["title"] == "Совет фонда"

    # read
    resp = await client.get(f"/api/v1/calendar-events/{event_id}", headers=device_headers)
    assert resp.status_code == 200, resp.text
    assert resp.json()["id"] == event_id

    # list
    resp = await client.get("/api/v1/calendar-events", headers=device_headers)
    assert resp.status_code == 200, resp.text
    assert event_id in _extract_ids(resp.json())

    # update (PATCH, частичное тело)
    resp = await client.patch(
        f"/api/v1/calendar-events/{event_id}",
        json={"title": "Обновлённый совет"},
        headers=device_headers,
    )
    assert resp.status_code == 200, resp.text
    assert resp.json()["title"] == "Обновлённый совет"

    # delete (soft delete)
    resp = await client.delete(f"/api/v1/calendar-events/{event_id}", headers=device_headers)
    assert resp.status_code in (200, 204), resp.text

    # после удаления — не найден
    resp = await client.get(f"/api/v1/calendar-events/{event_id}", headers=device_headers)
    assert resp.status_code in (404, 410), resp.text


async def test_calendar_due_and_ack_idempotent(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    # due = события, чьё время напоминания наступило (start_at - reminder_minutes <= now),
    # и которые ещё не отмечены (notified=false). Без reminder → напоминание в момент события,
    # поэтому событие в прошлом уже «due».
    created = await _create_event(
        client,
        device_headers,
        type="REMINDER",
        title="Напоминание",
        start_at="2020-01-01T09:00:00Z",
    )
    event_id = created["id"]

    # событие попадает в due
    resp = await client.get("/api/v1/calendar-events/due", headers=device_headers)
    assert resp.status_code == 200, resp.text
    assert event_id in _extract_ids(resp.json())

    # ack (помечаем как уведомлённое)
    resp = await client.post(
        "/api/v1/calendar-events/due/ack",
        json={"ids": [event_id]},
        headers=device_headers,
    )
    assert resp.status_code in (200, 204), resp.text

    # после ack событие больше не due
    resp = await client.get("/api/v1/calendar-events/due", headers=device_headers)
    assert resp.status_code == 200, resp.text
    assert event_id not in _extract_ids(resp.json())

    # повторный ack идемпотентен (не ошибка)
    resp = await client.post(
        "/api/v1/calendar-events/due/ack",
        json={"ids": [event_id]},
        headers=device_headers,
    )
    assert resp.status_code in (200, 204), resp.text
