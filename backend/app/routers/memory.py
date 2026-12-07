from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device, MemoryEntry, MemoryKind
from app.schemas import MemoryEntryCreate, MemoryEntryOut

router = APIRouter(prefix="/memory", tags=["memory"])


class MemoryPage(BaseModel):
    items: list[MemoryEntryOut]
    next_cursor: str | None = None


@router.post("", response_model=MemoryEntryOut, status_code=status.HTTP_201_CREATED)
async def create_memory(
    payload: MemoryEntryCreate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> MemoryEntryOut:
    entry = MemoryEntry(
        device_id=device.id,
        kind=payload.kind.value,
        content=payload.content,
        occurred_at=payload.occurred_at,
    )
    db.add(entry)
    await db.commit()
    await db.refresh(entry)
    return MemoryEntryOut.model_validate(entry)


@router.get("", response_model=MemoryPage)
async def list_memory(
    kind: MemoryKind | None = Query(None, description="Фильтр по типу записи"),
    occurred_at_from: datetime | None = Query(None, description="Нижняя граница occurred_at"),
    occurred_at_to: datetime | None = Query(None, description="Верхняя граница occurred_at"),
    cursor: str | None = Query(None, description="ID последнего элемента предыдущей страницы"),
    limit: int = Query(50, ge=1, le=200),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> MemoryPage:
    """Список записей памяти устройства с фильтрами и курсорной пагинацией (id uuid7)."""
    stmt = select(MemoryEntry).where(MemoryEntry.device_id == device.id)
    if kind is not None:
        stmt = stmt.where(MemoryEntry.kind == kind.value)
    if occurred_at_from is not None:
        stmt = stmt.where(MemoryEntry.occurred_at >= occurred_at_from)
    if occurred_at_to is not None:
        stmt = stmt.where(MemoryEntry.occurred_at <= occurred_at_to)
    if cursor:
        stmt = stmt.where(MemoryEntry.id > cursor)
    stmt = stmt.order_by(MemoryEntry.id.asc()).limit(limit + 1)

    rows = list((await db.scalars(stmt)).all())
    has_more = len(rows) > limit
    rows = rows[:limit]
    next_cursor = rows[-1].id if has_more and rows else None
    return MemoryPage(
        items=[MemoryEntryOut.model_validate(r) for r in rows],
        next_cursor=next_cursor,
    )


@router.delete("/{entry_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_memory(
    entry_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> Response:
    entry = await db.scalar(
        select(MemoryEntry).where(
            MemoryEntry.id == entry_id,
            MemoryEntry.device_id == device.id,
        )
    )
    if entry is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Запись памяти не найдена")
    await db.delete(entry)
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
