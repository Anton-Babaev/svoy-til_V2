"""Тесты полнотекстового поиска (SQLite — ILIKE) по календарю, контенту и памяти."""
import uuid
from datetime import datetime, timezone


async def test_search_across_scopes(client, device_headers):
    uniq = uuid.uuid4().hex[:8]

    # контент (требует Idempotency-Key)
    resp = await client.post(
        "/api/v1/content-materials",
        headers={**device_headers, "Idempotency-Key": str(uuid.uuid4())},
        json={"type": "NEWS", "title": f"Новость {uniq}", "body": "тело новости"},
    )
    assert resp.status_code in (200, 201), resp.text

    # календарь
    resp = await client.post(
        "/api/v1/calendar-events",
        headers=device_headers,
        json={
            "type": "TASK",
            "title": f"Задача {uniq}",
            "start_at": datetime.now(timezone.utc).isoformat(),
        },
    )
    assert resp.status_code in (200, 201), resp.text

    # память
    resp = await client.post(
        "/api/v1/memory",
        headers=device_headers,
        json={"kind": "FACT", "content": f"Факт {uniq}"},
    )
    assert resp.status_code == 201, resp.text

    resp = await client.get(f"/api/v1/search?q={uniq}", headers=device_headers)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert any(uniq in (i.get("title") or "") for i in data["content"])
    assert any(uniq in (i.get("title") or "") for i in data["calendar"])
    assert any(uniq in (i.get("content") or "") for i in data["memory"])


async def test_search_invalid_scope(client, device_headers):
    resp = await client.get("/api/v1/search?q=x&scope=bogus", headers=device_headers)
    assert resp.status_code == 422
