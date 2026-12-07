from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device, FeatureRequest
from app.schemas import FeatureRequestCreate, FeatureRequestOut, FeatureRequestUpdate

router = APIRouter(prefix="/feature-requests", tags=["feature-requests"])

ALLOWED_STATUSES = {"NEW", "IMPLEMENTED"}


class FeatureRequestPage(BaseModel):
    items: list[FeatureRequestOut]
    next_cursor: str | None = None


@router.post("", response_model=FeatureRequestOut, status_code=status.HTTP_201_CREATED)
async def create_feature_request(
    payload: FeatureRequestCreate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FeatureRequest:
    req = FeatureRequest(
        device_id=device.id,
        category=payload.category.value,
        title=payload.title,
        description=payload.description,
    )
    db.add(req)
    await db.commit()
    await db.refresh(req)
    return req


@router.get("", response_model=FeatureRequestPage)
async def list_feature_requests(
    cursor: str | None = Query(None, description="ID последнего элемента предыдущей страницы"),
    limit: int = Query(50, ge=1, le=100),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FeatureRequestPage:
    stmt = select(FeatureRequest).where(FeatureRequest.device_id == device.id)
    if cursor:
        stmt = stmt.where(FeatureRequest.id < cursor)
    stmt = stmt.order_by(FeatureRequest.id.desc()).limit(limit + 1)

    rows = list((await db.scalars(stmt)).all())
    has_more = len(rows) > limit
    rows = rows[:limit]
    return FeatureRequestPage(
        items=[FeatureRequestOut.model_validate(r) for r in rows],
        next_cursor=rows[-1].id if has_more and rows else None,
    )


async def _get_owned(req_id: str, device: Device, db: AsyncSession) -> FeatureRequest:
    req = await db.get(FeatureRequest, req_id)
    if req is None or req.device_id != device.id:
        raise HTTPException(status_code=404, detail="Заявка не найдена")
    return req


@router.patch("/{req_id}", response_model=FeatureRequestOut)
async def update_feature_request(
    req_id: str,
    payload: FeatureRequestUpdate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FeatureRequest:
    req = await _get_owned(req_id, device, db)
    if payload.title is not None:
        req.title = payload.title
    if payload.description is not None:
        req.description = payload.description
    if payload.status is not None:
        if payload.status not in ALLOWED_STATUSES:
            raise HTTPException(status_code=422, detail="Недопустимый статус")
        req.status = payload.status
    await db.commit()
    await db.refresh(req)
    return req


@router.delete("/{req_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_feature_request(
    req_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    req = await _get_owned(req_id, device, db)
    await db.delete(req)
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
