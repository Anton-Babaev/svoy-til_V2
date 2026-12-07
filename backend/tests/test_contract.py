"""Тесты контракта «типы контента ↔ сайт» (content_contract)."""
import uuid
from datetime import datetime, timezone


async def test_event_fields_valid(client, device_headers):
    now = datetime.now(timezone.utc).isoformat()
    resp = await client.post(
        "/api/v1/content-materials",
        headers={**device_headers, "Idempotency-Key": str(uuid.uuid4())},
        json={
            "type": "EVENT",
            "title": "Мероприятие",
            "fields": {"start_date": now, "end_date": now, "location": "Офис"},
        },
    )
    assert resp.status_code in (200, 201), resp.text


async def test_unknown_field_rejected(client, device_headers):
    now = datetime.now(timezone.utc).isoformat()
    resp = await client.post(
        "/api/v1/content-materials",
        headers={**device_headers, "Idempotency-Key": str(uuid.uuid4())},
        json={
            "type": "EVENT",
            "title": "Мероприятие",
            # опечатка в имени поля → должно отклониться (extra="forbid")
            "fields": {"start_date": now, "end_date": now, "locatoin": "Офис"},
        },
    )
    assert resp.status_code == 422, resp.text
