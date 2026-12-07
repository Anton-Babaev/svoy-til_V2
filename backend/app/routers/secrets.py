"""Роутер секретов (нулевое разглашение).

Сервер хранит только шифрблок (ciphertext / iv / tag) и метаданные `name`.
Открытый текст и ключи на сервер не попадают — расшифровка выполняется
исключительно на устройстве. Все операции строго ограничены `device_id`
авторизованного устройства.
"""

from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device, Secret
from app.schemas import SecretOut, SecretUpsert
from app.services.crypto import decode_b64, encode_b64, is_valid_uuid

router = APIRouter(prefix="/secrets", tags=["secrets"])

DEFAULT_LIMIT = 50
MAX_LIMIT = 100


class SecretDetailOut(BaseModel):
    """Полный шифрблок для расшифровки на устройстве (base64url)."""

    id: str
    name: str
    ciphertext: str
    iv: str
    tag: str
    kdf_params: dict | None
    version: int
    created_at: datetime
    updated_at: datetime


class SecretListOut(BaseModel):
    items: list[SecretOut]
    next_cursor: str | None = None


def _require_uuid(value: str, field: str) -> None:
    if not is_valid_uuid(value):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, f"Неверный формат {field}")


def _decode_payload(payload: SecretUpsert) -> tuple[bytes, bytes, bytes]:
    """Декодирует base64-поля шифрблока в bytes, пробрасывая ошибки формата как 422."""
    try:
        ciphertext = decode_b64(payload.ciphertext)
        iv = decode_b64(payload.iv)
        tag = decode_b64(payload.tag)
    except ValueError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)) from exc
    return ciphertext, iv, tag


async def _get_owned_secret(db: AsyncSession, secret_id: str, device: Device) -> Secret:
    secret = await db.scalar(
        select(Secret).where(Secret.id == secret_id, Secret.device_id == device.id)
    )
    if secret is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Секрет не найден")
    return secret


def _to_out(secret: Secret) -> SecretOut:
    return SecretOut(id=secret.id, name=secret.name, updated_at=secret.updated_at)


def _to_detail(secret: Secret) -> SecretDetailOut:
    return SecretDetailOut(
        id=secret.id,
        name=secret.name,
        ciphertext=encode_b64(secret.ciphertext),
        iv=encode_b64(secret.iv),
        tag=encode_b64(secret.tag),
        kdf_params=secret.kdf_params,
        version=secret.version,
        created_at=secret.created_at,
        updated_at=secret.updated_at,
    )


@router.post("", response_model=SecretOut, status_code=status.HTTP_201_CREATED)
async def create_secret(
    payload: SecretUpsert,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> SecretOut:
    ciphertext, iv, tag = _decode_payload(payload)
    secret = Secret(
        device_id=device.id,
        name=payload.name,
        ciphertext=ciphertext,
        iv=iv,
        tag=tag,
        kdf_params=payload.kdf_params,
        version=payload.version,
    )
    db.add(secret)
    await db.commit()
    await db.refresh(secret)
    return _to_out(secret)


@router.get("", response_model=SecretListOut)
async def list_secrets(
    cursor: str | None = None,
    limit: int = DEFAULT_LIMIT,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> SecretListOut:
    limit = max(1, min(limit, MAX_LIMIT))
    stmt = select(Secret).where(Secret.device_id == device.id)
    if cursor:
        _require_uuid(cursor, "cursor")
        stmt = stmt.where(Secret.id < cursor)
    stmt = stmt.order_by(Secret.id.desc()).limit(limit + 1)
    rows = (await db.scalars(stmt)).all()
    has_more = len(rows) > limit
    page = rows[:limit]
    return SecretListOut(
        items=[_to_out(s) for s in page],
        next_cursor=page[-1].id if (has_more and page) else None,
    )


@router.get("/{secret_id}", response_model=SecretDetailOut)
async def get_secret(
    secret_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> SecretDetailOut:
    _require_uuid(secret_id, "secret_id")
    secret = await _get_owned_secret(db, secret_id, device)
    return _to_detail(secret)


@router.put("/{secret_id}", response_model=SecretOut)
async def update_secret(
    secret_id: str,
    payload: SecretUpsert,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> SecretOut:
    _require_uuid(secret_id, "secret_id")
    secret = await _get_owned_secret(db, secret_id, device)
    ciphertext, iv, tag = _decode_payload(payload)
    secret.name = payload.name
    secret.ciphertext = ciphertext
    secret.iv = iv
    secret.tag = tag
    secret.kdf_params = payload.kdf_params
    secret.version = payload.version
    await db.commit()
    await db.refresh(secret)
    return _to_out(secret)


@router.delete("/{secret_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_secret(
    secret_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> Response:
    _require_uuid(secret_id, "secret_id")
    secret = await _get_owned_secret(db, secret_id, device)
    await db.delete(secret)
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
