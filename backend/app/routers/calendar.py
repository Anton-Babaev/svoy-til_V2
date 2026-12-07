"""Календарь: события, задачи, напоминания, дни рождения (soft delete)."""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from pydantic import BaseModel, Field
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import CalendarEvent, Device, EventType, utcnow
from app.schemas import CalendarEventCreate, CalendarEventOut, Page

router = APIRouter(prefix="/calendar-events", tags=["calendar"])


class CalendarEventUpdate(BaseModel):
    type: EventType | None = None
    title: str | None = Field(default=None, min_length=1, max_length=255)
    description: str | None = None
    start_at: datetime | None = None
    end_at: datetime | None = None
    all_day: bool | None = None
    location: str | None = None
    recurrence_rule: str | None = None
    reminder_minutes: int | None = None


class DueAckRequest(BaseModel):
    ids: list[str] = Field(min_length=1)


class DueAckOut(BaseModel):
    updated: int


async def _get_event(
    db: AsyncSession, device_id: str, event_id: str
) -> CalendarEvent | None:
    return await db.scalar(
        select(CalendarEvent).where(
            CalendarEvent.id == event_id,
            CalendarEvent.device_id == device_id,
            CalendarEvent.deleted_at.is_(None),
        )
    )


@router.post("", response_model=CalendarEventOut, status_code=status.HTTP_201_CREATED)
async def create_event(
    body: CalendarEventCreate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    event = CalendarEvent(
        device_id=device.id,
        type=body.type.value,
        title=body.title,
        description=body.description,
        start_at=body.start_at,
        end_at=body.end_at,
        all_day=body.all_day,
        location=body.location,
        recurrence_rule=body.recurrence_rule,
        reminder_minutes=body.reminder_minutes,
    )
    db.add(event)
    await db.commit()
    await db.refresh(event)
    return event


@router.get("", response_model=Page)
async def list_events(
    type_filter: str | None = Query(default=None, alias="type"),
    cursor: str | None = None,
    limit: int = Query(default=50, ge=1, le=100),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    q = select(CalendarEvent).where(
        CalendarEvent.device_id == device.id,
        CalendarEvent.deleted_at.is_(None),
    )
    if type_filter:
        q = q.where(CalendarEvent.type == type_filter)
    if cursor:
        q = q.where(CalendarEvent.id < cursor)
    q = q.order_by(CalendarEvent.id.desc()).limit(limit + 1)
    rows = list((await db.scalars(q)).all())
    items = rows[:limit]
    next_cursor = items[-1].id if len(rows) > limit else None
    return Page(
        items=[CalendarEventOut.model_validate(e) for e in items],
        next_cursor=next_cursor,
    )


def _as_utc(dt: datetime) -> datetime:
    """Нормализовать datetime в aware UTC (SQLite возвращает naive datetime)."""
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


@router.get("/due", response_model=Page)
async def due_events(
    limit: int = Query(default=50, ge=1, le=100),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    now = utcnow()
    rows = list((await db.scalars(
        select(CalendarEvent).where(
            CalendarEvent.device_id == device.id,
            CalendarEvent.deleted_at.is_(None),
            CalendarEvent.notified.is_(False),
        ).order_by(CalendarEvent.start_at.asc())
    )).all())
    # Напоминание наступило: start_at - reminder_minutes <= now (как в v1)
    due = [
        e for e in rows
        if _as_utc(e.start_at) - timedelta(minutes=e.reminder_minutes or 0) <= now
    ][:limit]
    return Page(
        items=[CalendarEventOut.model_validate(e) for e in due],
        next_cursor=None,
    )


@router.post("/due/ack", response_model=DueAckOut)
async def ack_due(
    body: DueAckRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    ids = list(dict.fromkeys(body.ids))
    result = await db.execute(
        update(CalendarEvent)
        .where(
            CalendarEvent.id.in_(ids),
            CalendarEvent.device_id == device.id,
        )
        .values(notified=True, updated_at=utcnow())
    )
    await db.commit()
    return DueAckOut(updated=result.rowcount)


@router.get("/{event_id}", response_model=CalendarEventOut)
async def get_event(
    event_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    event = await _get_event(db, device.id, event_id)
    if event is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Событие не найдено")
    return event


@router.patch("/{event_id}", response_model=CalendarEventOut)
async def patch_event(
    event_id: str,
    body: CalendarEventUpdate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    event = await _get_event(db, device.id, event_id)
    if event is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Событие не найдено")

    data = body.model_dump(exclude_unset=True)
    if data.get("type") is not None:
        data["type"] = data["type"].value
    for key, value in data.items():
        setattr(event, key, value)

    await db.commit()
    await db.refresh(event)
    return event


@router.delete("/{event_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_event(
    event_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    event = await _get_event(db, device.id, event_id)
    if event is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Событие не найдено")
    event.deleted_at = utcnow()
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
