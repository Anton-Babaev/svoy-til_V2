"""Сервис-хелперы для работы с шифрблоком (нулевое разглашение).

ВАЖНО: этот модуль НЕ содержит и никогда не должен содержать ключей,
открытого текста или операций шифрования/дешифрования. Шифрование и
дешифрование выполняются ТОЛЬКО на устройстве (Android Keystore). Сервер
лишь принимает base64-представление шифрблока, валидирует его формат,
преобразует его в bytes для хранения и обратно в base64 для выдачи.
"""

from __future__ import annotations

import base64
import binascii
import hashlib
import re
import uuid

# Символы base64 (стандартного и url-safe) + только концевой padding.
_B64_RE = re.compile(r"^[A-Za-z0-9+/_-]+={0,2}$")


def decode_b64(value: str) -> bytes:
    """Декодирует base64 (стандартный или url-safe) в bytes.

    Используется для полей шифрблока (ciphertext / iv / tag). Проверяет:
    * значение — строка;
    * непустое (после strip);
    * алфавит и padding корректны;
    * после декодирования получается непустая последовательность байт.

    Возбуждает ValueError при неверном формате.
    """
    if not isinstance(value, str):
        raise ValueError("base64-значение должно быть строкой")
    s = value.strip()
    if not s:
        raise ValueError("пустое base64-значение")
    if not _B64_RE.fullmatch(s):
        raise ValueError("неверный формат base64")
    padded = s + "=" * (-len(s) % 4)
    try:
        data = base64.b64decode(padded, altchars=b"-_", validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError("неверный формат base64") from exc
    if not data:
        raise ValueError("пустое base64-значение")
    return data


def encode_b64(data: bytes) -> str:
    """Кодирует bytes в base64url без заполнения (для полей шифрблока)."""
    if not isinstance(data, (bytes, bytearray, memoryview)):
        raise TypeError("ожидаются bytes")
    return base64.urlsafe_b64encode(bytes(data)).decode("ascii").rstrip("=")


def new_sha256():
    """Возвращает инкрементальный SHA-256 (для потокового расчёта чек-суммы документа)."""
    return hashlib.sha256()


def sha256_hex(data: bytes) -> str:
    """SHA-256 контрольная сумма (hex-строка, 64 символа)."""
    return hashlib.sha256(bytes(data)).hexdigest()


def is_valid_uuid(value: str) -> bool:
    """Проверяет, что строка является корректным UUID (для device_id и id ресурсов)."""
    if not isinstance(value, str) or not value:
        return False
    try:
        uuid.UUID(value)
    except (ValueError, AttributeError, TypeError):
        return False
    return True
