"""Регистрация и аутентификация устройств."""
from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request, status
from pydantic import BaseModel, ConfigDict
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.database import get_db
from app.deps import get_current_device
from app.models import Device, utcnow
from app.rate_limit import register_limiter
from app.schemas import RegisterRequest, RegisterResponse
from app.security import constant_time_compare, generate_device_token, hash_token

router = APIRouter(prefix="/auth", tags=["auth"])


class DeviceOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: str
    name: str | None
    push_token: str | None
    last_seen_at: datetime | None
    created_at: datetime


@router.post("/register", response_model=RegisterResponse, status_code=status.HTTP_201_CREATED)
async def register(body: RegisterRequest, request: Request, db: AsyncSession = Depends(get_db)):
    # За прокси (nginx) request.client.host = 127.0.0.1. nginx с
    # $proxy_add_x_forwarded_for добавляет реальный IP в КОНЕЦ списка, поэтому
    # берём последний элемент (B-В3: первый — подделывается клиентом).
    forwarded = (request.headers.get("x-forwarded-for") or "").strip()
    if forwarded:
        client_ip = forwarded.split(",")[-1].strip()
    else:
        client_ip = request.client.host if request.client else "unknown"
    if not client_ip:
        client_ip = request.client.host if request.client else "unknown"
    if not register_limiter.allow(client_ip, limit=5, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS,
            "Слишком много попыток регистрации. Попробуйте позже",
        )
    if not settings.registration_code:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "Регистрация не настроена")
    if not constant_time_compare(body.registration_code, settings.registration_code):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Неверный код регистрации")
    token = generate_device_token()
    device = Device(name=body.name, token_hash=hash_token(token), last_seen_at=utcnow())
    db.add(device)
    await db.commit()
    await db.refresh(device)
    # Токен отдаётся ровно один раз; в БД хранится только его SHA-256.
    return RegisterResponse(device_id=device.id, token=token)


@router.get("/me", response_model=DeviceOut)
async def me(
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    device.last_seen_at = utcnow()
    await db.commit()
    await db.refresh(device)
    return device


@router.post("/rotate", response_model=RegisterResponse)
async def rotate(
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    token = generate_device_token()
    device.token_hash = hash_token(token)
    await db.commit()
    await db.refresh(device)
    return RegisterResponse(device_id=device.id, token=token)
