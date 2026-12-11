"""Тесты медиа-файлов контента и тип-специфичных полей (контракт сайта)."""
import uuid

from app.services.site import remap_file_fields


def _create(client, headers, json):
    h = dict(headers)
    h["Idempotency-Key"] = str(uuid.uuid4())
    return client.post("/api/v1/content-materials", headers=h, json=json)


async def test_media_upload_list_download(client, device_headers):
    resp = await _create(
        client, device_headers,
        {"type": "NEWS", "title": "Новость с фото", "body": "Текст"},
    )
    assert resp.status_code == 201, resp.text
    mid = resp.json()["id"]

    files = {"file": ("cover.png", b"\x89PNG\r\n\x1a\nfake-bytes", "image/png")}
    resp = await client.post(
        f"/api/v1/content-materials/{mid}/media",
        headers=device_headers,
        data={"field": "image"},
        files=files,
    )
    assert resp.status_code == 201, resp.text
    media = resp.json()
    assert media["field"] == "image"
    media_id = media["id"]

    resp = await client.get(f"/api/v1/content-materials/{mid}/media", headers=device_headers)
    assert resp.status_code == 200
    assert len(resp.json()["items"]) == 1

    resp = await client.get(
        f"/api/v1/content-materials/{mid}/media/{media_id}", headers=device_headers
    )
    assert resp.status_code == 200
    assert resp.content == b"\x89PNG\r\n\x1a\nfake-bytes"


async def test_media_invalid_field_rejected(client, device_headers):
    resp = await _create(client, device_headers, {"type": "NEWS", "title": "x", "body": "y"})
    mid = resp.json()["id"]
    resp = await client.post(
        f"/api/v1/content-materials/{mid}/media",
        headers=device_headers,
        data={"field": "evil"},
        files={"file": ("a.txt", b"x", "text/plain")},
    )
    assert resp.status_code == 422


async def test_event_fields_validated(client, device_headers):
    # Валидные поля мероприятия сохраняются.
    resp = await _create(
        client, device_headers,
        {
            "type": "EVENT",
            "title": "Форум",
            "body": "Описание",
            "fields": {
                "start_date": "2026-12-20T10:00:00",
                "end_date": "2026-12-20T18:00:00",
                "location": "Москва",
            },
        },
    )
    assert resp.status_code == 201, resp.text
    assert resp.json()["fields"]["location"] == "Москва"


async def test_event_fields_invalid_rejected(client, device_headers):
    # Без обязательного start_date — 422.
    resp = await _create(
        client, device_headers,
        {"type": "EVENT", "title": "Форум", "body": "Описание", "fields": {"location": "Москва"}},
    )
    assert resp.status_code == 422


def test_remap_file_fields_news_cover():
    files = {
        "image": [("cover.jpg", b"x", "image/jpeg")],
        "images": [("g1.jpg", b"y", "image/jpeg")],
    }
    remapped = remap_file_fields("NEWS", files)
    assert "news_images" in remapped          # обложка → news_images
    assert "image" not in remapped
    assert "images" in remapped               # галерея без изменений


def test_remap_file_fields_other_types_unchanged():
    files = {"image": [("c.jpg", b"x", "image/jpeg")]}
    assert remap_file_fields("EVENT", files)["image"] == files["image"]
