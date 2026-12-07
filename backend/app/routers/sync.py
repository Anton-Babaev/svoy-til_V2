from __future__ import annotations

from datetime import datetime, timezone
from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel
from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import (
    CalendarEvent,
    ContentMaterial,
    Device,
    MemoryEntry,
    SyncState,
    SyncTombstone,
    utcnow,
)

router = APIRouter(prefix="/sync", tags=["sync"])

_ENTITIES = {"calendar", "content", "memory"}


class SyncAckRequest(BaseModel):
    entity: str
    cursor: str


@router.get("")
async def sync_changes(
    entity: str = Query(..., description="calendar | content | memory"),
    cursor: str | None = Query(None, description="ISO-8601 момент, после которого нужны изменения"),
    limit: int = Query(100, ge=1, le=500),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> dict[str, Any]:
    """Дельта изменений сущности после курсора (updated_at/created_at > cursor + soft-delete томбы)."""
    entity = entity.lower()
    if entity not in _ENTITIES:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            "entity должен быть одним из: calendar, content, memory",
        )
    since = _parse_cursor(cursor)

    if entity == "calendar":
        items, next_cursor = await _calendar_changes(db, device.id, since, limit)
    elif entity == "content":
        items, next_cursor = await _content_changes(db, device.id, since, limit)
    else:
        items, next_cursor = await _memory_changes(db, device.id, since, limit)

    return {"entity": entity, "items": items, "next_cursor": next_cursor}


@router.post("/ack")
async def sync_ack(
    payload: SyncAckRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> dict[str, Any]:
    """Подтвердить обработку изменений: обновить курсор SyncState для сущности."""
    entity = payload.entity.lower()
    if entity not in _ENTITIES:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            "entity должен быть одним из: calendar, content, memory",
        )
    normalized = _parse_cursor(payload.cursor, allow_empty=False)

    state = await db.get(SyncState, (device.id, entity))
    if state is None:
        state = SyncState(
            device_id=device.id, entity=entity, cursor=normalized.isoformat(), last_sync_at=utcnow()
        )
        db.add(state)
    else:
        state.cursor = normalized.isoformat()
        state.last_sync_at = utcnow()
    await db.commit()

    return {"entity": entity, "cursor": normalized.isoformat(), "last_sync_at": _iso(state.last_sync_at)}


# --------------------------------------------------------------------------- #
# Изменения по сущностям
# --------------------------------------------------------------------------- #

async def _calendar_changes(
    db: AsyncSession, device_id: str, since: datetime, limit: int
) -> tuple[list[dict[str, Any]], str]:
    # Созданные/изменённые (не удалённые) — soft-delete томбы отдаём отдельно.
    rows = await db.scalars(
        select(CalendarEvent)
        .where(
            CalendarEvent.device_id == device_id,
            CalendarEvent.deleted_at.is_(None),
            or_(CalendarEvent.updated_at > since, CalendarEvent.created_at > since),
        )
        .order_by(CalendarEvent.updated_at.asc())
        .limit(limit)
    )
    items: list[dict[str, Any]] = []
    latest = since
    for r in rows:
        items.append(_calendar_item(r))
        latest = _max_dt(latest, r.updated_at)

    tombs = await db.scalars(
        select(CalendarEvent)
        .where(
            CalendarEvent.device_id == device_id,
            CalendarEvent.deleted_at.is_not(None),
            CalendarEvent.deleted_at > since,
        )
        .order_by(CalendarEvent.deleted_at.asc())
        .limit(limit)
    )
    for r in tombs:
        items.append({"id": r.id, "deleted": True, "deleted_at": _iso(r.deleted_at)})
        latest = _max_dt(latest, r.deleted_at)

    return items, _iso(latest)


async def _content_changes(
    db: AsyncSession, device_id: str, since: datetime, limit: int
) -> tuple[list[dict[str, Any]], str]:
    rows = await db.scalars(
        select(ContentMaterial)
        .where(
            ContentMaterial.device_id == device_id,
            or_(ContentMaterial.updated_at > since, ContentMaterial.created_at > since),
        )
        .order_by(ContentMaterial.updated_at.asc())
        .limit(limit)
    )
    items: list[dict[str, Any]] = []
    latest = since
    for r in rows:
        items.append(_content_item(r))
        latest = _max_dt(latest, r.updated_at)

    # B-С1: tombstones для жёстко удалённого контента (таблица sync_tombstones).
    tombs = await db.scalars(
        select(SyncTombstone)
        .where(
            SyncTombstone.device_id == device_id,
            SyncTombstone.entity == "content",
            SyncTombstone.deleted_at > since,
        )
        .order_by(SyncTombstone.deleted_at.asc())
        .limit(limit)
    )
    for t in tombs:
        items.append({"id": t.entity_id, "deleted": True, "deleted_at": _iso(t.deleted_at)})
        latest = _max_dt(latest, t.deleted_at)
    return items, _iso(latest)


async def _memory_changes(
    db: AsyncSession, device_id: str, since: datetime, limit: int
) -> tuple[list[dict[str, Any]], str]:
    # У MemoryEntry нет updated_at — записи неизменяемы, синхронизируем только новые.
    rows = await db.scalars(
        select(MemoryEntry)
        .where(MemoryEntry.device_id == device_id, MemoryEntry.created_at > since)
        .order_by(MemoryEntry.created_at.asc())
        .limit(limit)
    )
    items: list[dict[str, Any]] = []
    latest = since
    for r in rows:
        items.append(_memory_item(r))
        latest = _max_dt(latest, r.created_at)
    return items, _iso(latest)


# --------------------------------------------------------------------------- #
# Сериализация
# --------------------------------------------------------------------------- #

def _calendar_item(r: CalendarEvent) -> dict[str, Any]:
    return {
        "id": r.id,
        "type": r.type,
        "title": r.title,
        "description": r.description,
        "start_at": _iso(r.start_at),
        "end_at": _iso(r.end_at),
        "all_day": r.all_day,
        "location": r.location,
        "recurrence_rule": r.recurrence_rule,
        "reminder_minutes": r.reminder_minutes,
        "deleted": False,
        "updated_at": _iso(r.updated_at),
    }


def _content_item(r: ContentMaterial) -> dict[str, Any]:
    return {
        "id": r.id,
        "type": r.type,
        "status": r.status,
        "title": r.title,
        "preview": r.preview,
        "body": r.body,
        "fields": r.fields,
        "updated_at": _iso(r.updated_at),
    }


def _memory_item(r: MemoryEntry) -> dict[str, Any]:
    return {
        "id": r.id,
        "kind": r.kind,
        "content": r.content,
        "occurred_at": _iso(r.occurred_at),
        "created_at": _iso(r.created_at),
    }


# --------------------------------------------------------------------------- #
# Утилиты
# --------------------------------------------------------------------------- #

def _parse_cursor(cursor: str | None, *, allow_empty: bool = True) -> datetime:
    s = (cursor or "").strip()
    if not s:
        if allow_empty:
            return datetime(1970, 1, 1, tzinfo=timezone.utc)
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            "cursor обязателен и должен быть в ISO-8601 формате",
        )
    try:
        dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
    except ValueError as exc:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            "cursor должен быть в ISO-8601 формате",
        ) from exc
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def _max_dt(a: datetime, b: datetime | None) -> datetime:
    if b is None:
        return a
    b = _ensure_aware(b)
    return b if b > _ensure_aware(a) else a


def _ensure_aware(dt: datetime) -> datetime:
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt


def _iso(dt: datetime | None) -> str | None:
    if dt is None:
        return None
    return _ensure_aware(dt).isoformat()
