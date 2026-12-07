"""Бэкап контактов (нулевое разглашение: сервер хранит только шифрблок)."""
from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import ContactBackup, Device
from app.schemas import ContactBackupOut, ContactBackupUpsert
from app.services.crypto import decode_b64, encode_b64

router = APIRouter(prefix="/contacts", tags=["contacts"])


def _decode_b64(value: str, field: str) -> bytes:
    # Клиент шлёт base64url без padding (java.util.Base64.getUrlEncoder()).
    # decode_b64 принимает и стандартный, и url-safe алфавит, с/без padding (B-К1).
    try:
        return decode_b64(value)
    except ValueError as exc:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY, f"Некорректный base64 в поле {field}"
        ) from exc


def _to_out(backup: ContactBackup) -> ContactBackupOut:
    # Отдаём в том же wire-формате, что и получаем: base64url без padding.
    return ContactBackupOut(
        ciphertext=encode_b64(backup.ciphertext),
        iv=encode_b64(backup.iv),
        tag=encode_b64(backup.tag),
        checksum=backup.checksum,
        updated_at=backup.updated_at,
    )


@router.post("/backup", response_model=ContactBackupOut)
async def upsert_backup(
    body: ContactBackupUpsert,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    ciphertext = _decode_b64(body.ciphertext, "ciphertext")
    iv = _decode_b64(body.iv, "iv")
    tag = _decode_b64(body.tag, "tag")

    existing = await db.scalar(
        select(ContactBackup).where(ContactBackup.device_id == device.id)
    )
    if existing is None:
        existing = ContactBackup(
            device_id=device.id,
            ciphertext=ciphertext,
            iv=iv,
            tag=tag,
            checksum=body.checksum,
        )
        db.add(existing)
    else:
        existing.ciphertext = ciphertext
        existing.iv = iv
        existing.tag = tag
        existing.checksum = body.checksum

    await db.commit()
    await db.refresh(existing)
    return _to_out(existing)


@router.get("/backup", response_model=ContactBackupOut)
async def get_backup(
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    backup = await db.scalar(
        select(ContactBackup).where(ContactBackup.device_id == device.id)
    )
    if backup is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Бэкап контактов не найден")
    return _to_out(backup)


@router.delete("/backup", status_code=status.HTTP_204_NO_CONTENT)
async def delete_backup(
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    backup = await db.scalar(
        select(ContactBackup).where(ContactBackup.device_id == device.id)
    )
    if backup is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Бэкап контактов не найден")
    await db.delete(backup)
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
