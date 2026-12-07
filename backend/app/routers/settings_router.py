"""Настройки устройства (ключ-значение)."""
from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device, Setting

router = APIRouter(prefix="/settings", tags=["settings"])


class SettingValue(BaseModel):
    value: str


class SettingOut(BaseModel):
    key: str
    value: str


@router.get("")
async def get_settings(
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> dict[str, str]:
    rows = (await db.scalars(select(Setting).where(Setting.device_id == device.id))).all()
    return {row.key: row.value for row in rows}


@router.put("/{key}", response_model=SettingOut)
async def put_setting(
    key: str,
    body: SettingValue,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    if len(key) > 64:
        raise HTTPException(status_code=400, detail="Ключ настройки слишком длинный (максимум 64 символа)")
    existing = await db.scalar(
        select(Setting).where(Setting.device_id == device.id, Setting.key == key)
    )
    if existing is None:
        existing = Setting(device_id=device.id, key=key, value=body.value)
        db.add(existing)
    else:
        existing.value = body.value
    await db.commit()
    await db.refresh(existing)
    return SettingOut(key=existing.key, value=existing.value)
