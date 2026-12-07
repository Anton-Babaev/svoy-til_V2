"""Тесты секретов (нулевое разглашение): сохранение и получение шифрблока.

Сервер хранит только шифрблок (ciphertext / iv / tag) и метаданные `name`;
открытого текста (поля `value`) в ответах быть не должно.
"""

from __future__ import annotations

import base64

import httpx


def _b64url_decode(value: str) -> bytes:
    """Декодирует base64url (с padding или без него)."""
    return base64.urlsafe_b64decode(value + "=" * (-len(value) % 4))


async def test_secret_store_and_fetch_cipherblock(
    client: httpx.AsyncClient, device_headers: dict[str, str]
) -> None:
    plaintext = b"top-secret-plaintext-value"
    iv = b"123456789012"       # 12 байт (AES-GCM nonce)
    tag = b"1234567890123456"  # 16 байт (AES-GCM тег)

    ciphertext_b64 = base64.b64encode(plaintext).decode("ascii")
    iv_b64 = base64.b64encode(iv).decode("ascii")
    tag_b64 = base64.b64encode(tag).decode("ascii")

    resp = await client.post(
        "/api/v1/secrets",
        json={
            "name": "my-secret",
            "ciphertext": ciphertext_b64,
            "iv": iv_b64,
            "tag": tag_b64,
        },
        headers=device_headers,
    )
    assert resp.status_code in (200, 201), resp.text
    meta = resp.json()

    # POST возвращает только метаданные (id + name), без шифрблока и без plaintext
    assert meta["name"] == "my-secret"
    assert meta["id"]
    assert "ciphertext" not in meta
    assert "value" not in meta
    secret_id = meta["id"]

    # GET возвращает шифрблок (base64), но НЕ plaintext
    resp = await client.get(f"/api/v1/secrets/{secret_id}", headers=device_headers)
    assert resp.status_code == 200, resp.text
    detail = resp.json()

    # шифрблок корректно «переживает» сохранение и выдаётся обратно
    assert _b64url_decode(detail["ciphertext"]) == plaintext
    assert _b64url_decode(detail["iv"]) == iv
    assert _b64url_decode(detail["tag"]) == tag
    # сервер не должен отдавать plaintext-поле value
    assert "value" not in detail
