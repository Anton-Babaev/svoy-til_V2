"""Тесты раздела «Фичи» (запросы на доработку)."""


async def test_features_crud(client, device_headers):
    resp = await client.post(
        "/api/v1/feature-requests",
        headers=device_headers,
        json={"category": "BUG", "title": "Кнопка не работает", "description": "Описание бага"},
    )
    assert resp.status_code == 201, resp.text
    data = resp.json()
    assert data["category"] == "BUG"
    assert data["title"] == "Кнопка не работает"
    fid = data["id"]

    resp = await client.get("/api/v1/feature-requests", headers=device_headers)
    assert resp.status_code == 200
    assert any(i["id"] == fid for i in resp.json()["items"])


async def test_features_requires_auth(client):
    resp = await client.post(
        "/api/v1/feature-requests",
        json={"category": "FEATURE", "title": "Хочу фичу"},
    )
    assert resp.status_code == 401


async def test_feature_update_and_delete(client, device_headers):
    resp = await client.post(
        "/api/v1/feature-requests",
        headers=device_headers,
        json={"category": "FEATURE", "title": "Черновик", "description": "описание"},
    )
    fid = resp.json()["id"]

    resp = await client.patch(
        f"/api/v1/feature-requests/{fid}",
        headers=device_headers,
        json={"title": "Новый заголовок", "status": "IMPLEMENTED"},
    )
    assert resp.status_code == 200, resp.text
    assert resp.json()["title"] == "Новый заголовок"
    assert resp.json()["status"] == "IMPLEMENTED"

    resp = await client.patch(
        f"/api/v1/feature-requests/{fid}",
        headers=device_headers,
        json={"status": "BOGUS"},
    )
    assert resp.status_code == 422

    resp = await client.delete(f"/api/v1/feature-requests/{fid}", headers=device_headers)
    assert resp.status_code == 204

    resp = await client.get("/api/v1/feature-requests", headers=device_headers)
    assert not any(i["id"] == fid for i in resp.json()["items"])
