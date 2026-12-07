"""Тесты модуля «Документы» (нулевое разглашение: сервер хранит только шифрблоб)."""
import app.routers.documents as docs


async def test_upload_list_download_delete(client, device_headers, monkeypatch, tmp_path):
    # перенаправляем хранилище шифрблобов во временный каталог
    monkeypatch.setattr(docs, "UPLOAD_DIR", tmp_path)

    blob = b"\x00encrypted-passport-bytes\xff\x01\x02"
    resp = await client.post(
        "/api/v1/files",
        headers=device_headers,
        data={"name": "паспорт.enc"},
        files={"file": ("passport.enc", blob, "application/octet-stream")},
    )
    assert resp.status_code == 201, resp.text
    meta = resp.json()
    assert meta["name"] == "паспорт.enc"
    assert meta["size"] == len(blob)
    file_id = meta["id"]

    # список
    resp = await client.get("/api/v1/files", headers=device_headers)
    assert resp.status_code == 200
    assert any(i["id"] == file_id for i in resp.json()["items"])

    # скачивание: возвращается шифрблоб байт-в-байт (без расшифровки на сервере)
    resp = await client.get(f"/api/v1/files/{file_id}", headers=device_headers)
    assert resp.status_code == 200
    assert resp.content == blob

    # удаление
    resp = await client.delete(f"/api/v1/files/{file_id}", headers=device_headers)
    assert resp.status_code == 204
    resp = await client.get(f"/api/v1/files/{file_id}", headers=device_headers)
    assert resp.status_code == 404


async def test_upload_requires_auth(client):
    resp = await client.post(
        "/api/v1/files",
        data={"name": "x"},
        files={"file": ("x.bin", b"data", "application/octet-stream")},
    )
    assert resp.status_code == 401


async def test_empty_file_rejected(client, device_headers, monkeypatch, tmp_path):
    monkeypatch.setattr(docs, "UPLOAD_DIR", tmp_path)
    resp = await client.post(
        "/api/v1/files",
        headers=device_headers,
        data={"name": "empty.bin"},
        files={"file": ("empty.bin", b"", "application/octet-stream")},
    )
    assert resp.status_code == 422
