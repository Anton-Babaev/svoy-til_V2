from __future__ import annotations

from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.models import Device
from app.security import hash_token

bearer = HTTPBearer(auto_error=False)


async def get_current_device(
    creds: HTTPAuthorizationCredentials | None = Depends(bearer),
    db: AsyncSession = Depends(get_db),
) -> Device:
    if creds is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Требуется токен устройства")
    device = await db.scalar(
        select(Device).where(Device.token_hash == hash_token(creds.credentials))
    )
    if device is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Неизвестное устройство")
    return device
