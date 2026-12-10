"""Приём диагностических логов с устройств (разбор багов голоса и обновлений).

POST /diagnostics (multipart): log_text (текст лога) + опционально audio (последняя
голосовая команда в WAV, если пользователь включил тумблер). Файлы складываются
в uploads/diagnostics/ — разработчик читает их по SSH.
"""
from __future__ import annotations

import os
from datetime import datetime, timezone
from pathlib import Path

import structlog
from fastapi import APIRouter, Depends, File, Form, HTTPException, UploadFile, status
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device
from app.rate_limit import diagnostics_limiter

log = structlog.get_logger()

router = APIRouter(prefix="/diagnostics", tags=["diagnostics"])

MAX_LOG_BYTES = 500 * 1024      # 500 КБ текста лога
MAX_AUDIO_BYTES = 5 * 1024 * 1024  # 5 МБ аудио
DIAG_DIR = Path(os.environ.get(
    "DIAG_DIR", Path(__file__).resolve().parents[2] / "uploads" / "diagnostics"
))


@router.post("", status_code=status.HTTP_202_ACCEPTED)
async def submit_diagnostics(
    log_text: str = Form(...),
    audio: UploadFile | None = File(default=None),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> dict:
    del db  # БД не нужна — просто принимаем файлы
    if not diagnostics_limiter.allow(device.id, limit=6, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много отчётов. Попробуйте позже"
        )

    log_bytes = log_text.encode("utf-8")
    if len(log_bytes) > MAX_LOG_BYTES:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "Лог слишком большой")

    DIAG_DIR.mkdir(parents=True, exist_ok=True)
    ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    safe_id = device.id[:8]

    log_path = DIAG_DIR / f"{ts}-{safe_id}.log"
    log_path.write_text(log_text, encoding="utf-8")

    audio_saved = False
    if audio is not None:
        data = await audio.read(MAX_AUDIO_BYTES + 1)
        if len(data) > MAX_AUDIO_BYTES:
            raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "Аудио слишком большое")
        if data:
            audio_path = DIAG_DIR / f"{ts}-{safe_id}.wav"
            audio_path.write_bytes(data)
            audio_saved = True

    log.info("diagnostics_received", device_id=device.id, file=log_path.name, audio=audio_saved)
    return {"ok": True, "audio_saved": audio_saved}
