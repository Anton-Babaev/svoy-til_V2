"""Тесты бэкапа контактов (zero-knowledge, base64url без padding — регрессия B-К1)."""
import base64


def _b64url(data: bytes) -> str:
    """Точно как клиент: java.util.Base64.getUrlEncoder().withoutPadding()."""
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


async def test_backup_upsert_get_delete_roundtrip(client, device_headers):
    ciphertext = b"\x01" * 32
    iv = b"\x02" * 12
    tag = b"\x03" * 16

    # POST: url-safe base64 БЕЗ padding — раньше падал 400 (B-К1)
    resp = await client.post(
        "/api/v1/contacts/backup",
        headers=device_headers,
        json={
            "ciphertext": _b64url(ciphertext),
            "iv": _b64url(iv),
            "tag": _b64url(tag),
            "checksum": "abc123",
        },
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["checksum"] == "abc123"

    # GET: те же байты, тот же wire-формат (base64url без padding)
    resp = await client.get("/api/v1/contacts/backup", headers=device_headers)
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert base64.urlsafe_b64decode(data["ciphertext"] + "==") == ciphertext
    assert base64.urlsafe_b64decode(data["iv"] + "==") == iv
    assert base64.urlsafe_b64decode(data["tag"] + "==") == tag

    # повторный POST — перезапись, а не дубликат
    resp = await client.post(
        "/api/v1/contacts/backup",
        headers=device_headers,
        json={
            "ciphertext": _b64url(b"new-cipher"),
            "iv": _b64url(iv),
            "tag": _b64url(tag),
        },
    )
    assert resp.status_code == 200
    resp = await client.get("/api/v1/contacts/backup", headers=device_headers)
    assert base64.urlsafe_b64decode(resp.json()["ciphertext"] + "==") == b"new-cipher"

    # DELETE → 204, затем GET → 404
    resp = await client.delete("/api/v1/contacts/backup", headers=device_headers)
    assert resp.status_code == 204
    resp = await client.get("/api/v1/contacts/backup", headers=device_headers)
    assert resp.status_code == 404


async def test_backup_accepts_standard_and_padded_base64(client, device_headers):
    """decode_b64 принимает и стандартный алфавит с padding (обратная совместимость)."""
    ciphertext = b"\x04" * 24
    resp = await client.post(
        "/api/v1/contacts/backup",
        headers=device_headers,
        json={
            "ciphertext": base64.b64encode(ciphertext).decode("ascii"),
            "iv": base64.b64encode(b"\x05" * 12).decode("ascii"),
            "tag": base64.b64encode(b"\x06" * 16).decode("ascii"),
        },
    )
    assert resp.status_code == 200, resp.text


async def test_backup_invalid_base64_rejected(client, device_headers):
    resp = await client.post(
        "/api/v1/contacts/backup",
        headers=device_headers,
        json={"ciphertext": "!!!not-base64!!!", "iv": "AAAA", "tag": "BBBB"},
    )
    assert resp.status_code == 422, resp.text


async def test_backup_requires_auth(client):
    resp = await client.post(
        "/api/v1/contacts/backup",
        json={"ciphertext": "AAAA", "iv": "BBBB", "tag": "CCCC"},
    )
    assert resp.status_code == 401
