"""Проверка обновлений APK (значения из настроек сервера)."""
from __future__ import annotations

from fastapi import APIRouter, Depends
from pydantic import BaseModel

from app.config import settings
from app.deps import get_current_device
from app.models import Device

router = APIRouter(prefix="/updates", tags=["updates"])


class UpdatesLatestOut(BaseModel):
    latest_app_version_code: int
    latest_app_version_name: str
    apk_sha256: str
    apk_url: str
    release_notes: str = ""


@router.get("/latest", response_model=UpdatesLatestOut)
async def latest(device: Device = Depends(get_current_device)) -> UpdatesLatestOut:
    return UpdatesLatestOut(
        latest_app_version_code=settings.latest_app_version_code,
        latest_app_version_name=settings.latest_app_version_name,
        apk_sha256=settings.apk_sha256,
        apk_url=settings.apk_url,
        release_notes=settings.release_notes,
    )
