"""Тесты модуля «Память» (CRUD)."""


async def test_memory_crud(client, device_headers):
    resp = await client.post(
        "/api/v1/memory",
        headers=device_headers,
        json={"kind": "FACT", "content": "Запомнить: встреча с партнёром"},
    )
    assert resp.status_code == 201, resp.text
    data = resp.json()
    assert data["kind"] == "FACT"
    entry_id = data["id"]

    resp = await client.get("/api/v1/memory", headers=device_headers)
    assert resp.status_code == 200
    assert any(i["id"] == entry_id for i in resp.json()["items"])

    # фильтр по kind
    resp = await client.get("/api/v1/memory?kind=AGREEMENT", headers=device_headers)
    assert resp.status_code == 200
    assert not any(i["id"] == entry_id for i in resp.json()["items"])

    resp = await client.delete(f"/api/v1/memory/{entry_id}", headers=device_headers)
    assert resp.status_code == 204
    resp = await client.get("/api/v1/memory", headers=device_headers)
    assert not any(i["id"] == entry_id for i in resp.json()["items"])
