from __future__ import annotations

from datetime import datetime, timezone
from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.sql.elements import ColumnElement

from app.database import get_db
from app.deps import get_current_device
from app.models import CalendarEvent, ContentMaterial, Device, MemoryEntry

router = APIRouter(prefix="/search", tags=["search"])

_SCOPES = {"calendar", "content", "memory"}


@router.get("")
async def search(
    q: str = Query(..., min_length=1, max_length=500, description="Поисковый запрос"),
    scope: str = Query("calendar,content,memory", description="Через запятую: calendar,content,memory"),
    limit: int = Query(20, ge=1, le=50),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> dict[str, list[dict[str, Any]]]:
    """Полнотекстовый поиск (Postgres FTS, SQLite — ILIKE) по календарю, контенту и памяти."""
    scopes = [s.strip().lower() for s in scope.split(",") if s.strip()]
    if not scopes:
        scopes = sorted(_SCOPES)
    invalid = [s for s in scopes if s not in _SCOPES]
    if invalid:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_ENTITY,
            f"Недопустимые значения scope: {', '.join(invalid)}",
        )

    dialect = db.get_bind().dialect.name

    result: dict[str, list[dict[str, Any]]] = {"calendar": [], "content": [], "memory": []}
    if "calendar" in scopes:
        result["calendar"] = await _search_calendar(db, device.id, q, dialect, limit)
    if "content" in scopes:
        result["content"] = await _search_content(db, device.id, q, dialect, limit)
    if "memory" in scopes:
        result["memory"] = await _search_memory(db, device.id, q, dialect, limit)
    return result


# --------------------------------------------------------------------------- #
# FTS / ILIKE
# --------------------------------------------------------------------------- #

def _fts(column: Any, q: str, dialect: str) -> ColumnElement[bool]:
    if dialect == "postgresql":
        tsvector = func.to_tsvector("russian", column)
        tsquery = func.plainto_tsquery("russian", q)
        return tsvector.op("@@")(tsquery)
    return column.ilike(_like(q), escape="\\")


def _like(q: str) -> str:
    return "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"


# --------------------------------------------------------------------------- #
# Поиск по сущностям
# --------------------------------------------------------------------------- #

async def _search_calendar(
    db: AsyncSession, device_id: str, q: str, dialect: str, limit: int
) -> list[dict[str, Any]]:
    cond = or_(
        _fts(CalendarEvent.title, q, dialect),
        _fts(CalendarEvent.description, q, dialect),
        _fts(CalendarEvent.location, q, dialect),
    )
    rows = await db.scalars(
        select(CalendarEvent)
        .where(CalendarEvent.device_id == device_id, CalendarEvent.deleted_at.is_(None), cond)
        .order_by(CalendarEvent.start_at.desc())
        .limit(limit)
    )
    return [
        {
            "id": r.id,
            "type": r.type,
            "title": r.title,
            "description": r.description,
            "start_at": _iso(r.start_at),
            "end_at": _iso(r.end_at),
            "location": r.location,
        }
        for r in rows
    ]


async def _search_content(
    db: AsyncSession, device_id: str, q: str, dialect: str, limit: int
) -> list[dict[str, Any]]:
    cond = or_(
        _fts(ContentMaterial.title, q, dialect),
        _fts(ContentMaterial.preview, q, dialect),
        _fts(ContentMaterial.body, q, dialect),
    )
    rows = await db.scalars(
        select(ContentMaterial)
        .where(ContentMaterial.device_id == device_id, cond)
        .order_by(ContentMaterial.updated_at.desc())
        .limit(limit)
    )
    return [
        {
            "id": r.id,
            "type": r.type,
            "status": r.status,
            "title": r.title,
            "preview": r.preview,
        }
        for r in rows
    ]


async def _search_memory(
    db: AsyncSession, device_id: str, q: str, dialect: str, limit: int
) -> list[dict[str, Any]]:
    cond = _fts(MemoryEntry.content, q, dialect)
    rows = await db.scalars(
        select(MemoryEntry)
        .where(MemoryEntry.device_id == device_id, cond)
        .order_by(MemoryEntry.created_at.desc())
        .limit(limit)
    )
    return [
        {
            "id": r.id,
            "kind": r.kind,
            "content": r.content,
            "occurred_at": _iso(r.occurred_at),
            "created_at": _iso(r.created_at),
        }
        for r in rows
    ]


def _iso(dt: datetime | None) -> str | None:
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.isoformat()
