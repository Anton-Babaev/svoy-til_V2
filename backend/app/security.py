from __future__ import annotations

import hashlib
import hmac
import secrets


def generate_device_token() -> str:
    """Случайный токен устройства (256 бит, url-safe)."""
    return secrets.token_urlsafe(32)


def hash_token(token: str) -> str:
    """В БД хранится только SHA-256 токена."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def constant_time_compare(a: str, b: str) -> bool:
    return hmac.compare_digest(a.encode("utf-8"), b.encode("utf-8"))
