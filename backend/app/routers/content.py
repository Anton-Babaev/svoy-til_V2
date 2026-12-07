"""Контент: материалы, согласование, публикация и повторная публикация."""
from __future__ import annotations

import hashlib
import json
import uuid
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Response, status
from fastapi.encoders import jsonable_encoder
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import (
    Approval,
    ApprovalDecision,
    ContentMaterial,
    ContentStatus,
    ContentType,
    Device,
    IdempotencyKey,
    Platform,
    Publication,
    PublicationStatus,
    SyncTombstone,
    utcnow,
)
from app.schemas import ApprovalRequest, ContentMaterialCreate, ContentMaterialOut, Page
from app.services import social

router = APIRouter(prefix="/content-materials", tags=["content"])

# «Частично опубликовано»: часть площадок вернула ошибку (в перечне ContentStatus
# такого значения нет — см. openQuestions).
PARTIAL_STATUS = "PARTIAL"
IDEMPOTENCY_TTL = timedelta(days=1)


class ContentMaterialUpdate(BaseModel):
    type: ContentType | None = None
    title: str | None = Field(default=None, min_length=1, max_length=255)
    preview: str | None = None
    body: str | None = None
    fields: dict | None = None
    submit: bool = False


class PublishRequest(BaseModel):
    platforms: list[Platform] = Field(min_length=1)


class PublicationOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: str
    platform: str
    status: str
    external_id: str | None
    error: str | None
    published_at: datetime | None
    created_at: datetime


class PublishResult(BaseModel):
    material: ContentMaterialOut
    publications: list[PublicationOut]


class ApproveResult(BaseModel):
    material: ContentMaterialOut
    decision: str
    comment: str | None


def _hash(payload: dict) -> str:
    return hashlib.sha256(
        json.dumps(payload, sort_keys=True, ensure_ascii=False).encode("utf-8")
    ).hexdigest()


async def _get_material(
    db: AsyncSession, device_id: str, material_id: str
) -> ContentMaterial | None:
    return await db.scalar(
        select(ContentMaterial).where(
            ContentMaterial.id == material_id,
            ContentMaterial.device_id == device_id,
        )
    )


@router.post("", response_model=ContentMaterialOut, status_code=status.HTTP_201_CREATED)
async def create_material(
    body: ContentMaterialCreate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
):
    if not idempotency_key:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Требуется заголовок Idempotency-Key (UUID)")
    try:
        key = str(uuid.UUID(idempotency_key))
    except ValueError:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Idempotency-Key должен быть корректным UUID") from None
    request_hash = _hash(body.model_dump(mode="json"))

    existing = await db.scalar(select(IdempotencyKey).where(IdempotencyKey.key == key))
    if existing is not None:
        if existing.device_id != device.id:
            raise HTTPException(status.HTTP_409_CONFLICT, "Ключ идемпотентности уже использован другим устройством")
        if existing.request_hash != request_hash:
            raise HTTPException(status.HTTP_409_CONFLICT, "Тот же Idempotency-Key, но другое тело запроса")
        if existing.response is not None:
            return JSONResponse(status_code=existing.status_code or 200, content=existing.response)
        raise HTTPException(status.HTTP_409_CONFLICT, "Запрос с этим Idempotency-Key ещё обрабатывается")

    material = ContentMaterial(
        device_id=device.id,
        type=body.type.value,
        status=ContentStatus.DRAFT.value,
        title=body.title,
        preview=body.preview,
        body=body.body,
        fields=body.fields,
    )
    db.add(material)
    await db.flush()
    out = ContentMaterialOut.model_validate(material)
    db.add(
        IdempotencyKey(
            key=key,
            device_id=device.id,
            request_hash=request_hash,
            response=jsonable_encoder(out),
            status_code=201,
            expires_at=utcnow() + IDEMPOTENCY_TTL,
        )
    )
    await db.commit()
    return out


@router.get("", response_model=Page)
async def list_materials(
    status_filter: str | None = Query(default=None, alias="status"),
    cursor: str | None = None,
    limit: int = Query(default=50, ge=1, le=100),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    q = select(ContentMaterial).where(ContentMaterial.device_id == device.id)
    if status_filter:
        q = q.where(ContentMaterial.status == status_filter)
    if cursor:
        q = q.where(ContentMaterial.id < cursor)
    q = q.order_by(ContentMaterial.id.desc()).limit(limit + 1)
    rows = list((await db.scalars(q)).all())
    items = rows[:limit]
    next_cursor = items[-1].id if len(rows) > limit else None
    return Page(
        items=[ContentMaterialOut.model_validate(m) for m in items],
        next_cursor=next_cursor,
    )


@router.get("/{material_id}", response_model=ContentMaterialOut)
async def get_material(
    material_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    material = await _get_material(db, device.id, material_id)
    if material is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")
    return material


@router.patch("/{material_id}", response_model=ContentMaterialOut)
async def patch_material(
    material_id: str,
    body: ContentMaterialUpdate,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    material = await _get_material(db, device.id, material_id)
    if material is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")

    data = body.model_dump(exclude_unset=True, exclude={"submit"})
    # Клиент (kotlinx.serialization) может прислать явные null — не обнуляем поля,
    # иначе setattr(material, key, None) роняет NOT NULL constraint (например, type).
    data = {k: v for k, v in data.items() if v is not None}
    if data.get("type") is not None:
        data["type"] = data["type"].value
    for key, value in data.items():
        setattr(material, key, value)

    if body.submit:
        if material.status != ContentStatus.DRAFT.value:
            raise HTTPException(status.HTTP_409_CONFLICT, "На согласование можно отправить только черновик (DRAFT)")
        material.status = ContentStatus.ON_APPROVAL.value

    await db.commit()
    await db.refresh(material)
    return material


@router.delete("/{material_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_material(
    material_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    material = await _get_material(db, device.id, material_id)
    if material is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")
    await db.delete(material)
    # B-С1: жёсткое удаление + tombstone — другие устройства узнают об удалении через /sync.
    db.add(SyncTombstone(device_id=device.id, entity="content", entity_id=material_id))
    await db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/{material_id}/approve", response_model=ApproveResult)
async def approve_material(
    material_id: str,
    body: ApprovalRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    new_status = (
        ContentStatus.APPROVED.value
        if body.decision == ApprovalDecision.APPROVE
        else ContentStatus.REJECTED.value
    )
    result = await db.execute(
        update(ContentMaterial)
        .where(
            ContentMaterial.id == material_id,
            ContentMaterial.device_id == device.id,
            ContentMaterial.status == ContentStatus.ON_APPROVAL.value,
        )
        .values(status=new_status, updated_at=utcnow())
    )
    if result.rowcount == 0:
        material = await _get_material(db, device.id, material_id)
        if material is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")
        raise HTTPException(status.HTTP_409_CONFLICT, "Материал не находится на согласовании (возможна гонка)")

    db.add(
        Approval(
            material_id=material_id,
            device_id=device.id,
            decision=body.decision.value,
            comment=body.comment,
        )
    )
    await db.commit()
    material = await _get_material(db, device.id, material_id)
    return ApproveResult(
        material=ContentMaterialOut.model_validate(material),
        decision=body.decision.value,
        comment=body.comment,
    )


@router.post("/{material_id}/publish", response_model=PublishResult)
async def publish_material(
    material_id: str,
    body: PublishRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    material = await _get_material(db, device.id, material_id)
    if material is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")
    if material.status != ContentStatus.APPROVED.value:
        raise HTTPException(
            status.HTTP_409_CONFLICT,
            "Публикация возможна только после согласования (статус APPROVED)",
        )

    platforms = list(dict.fromkeys(body.platforms))
    pubs: list[Publication] = []
    for platform in platforms:
        existing = await db.scalar(
            select(Publication).where(
                Publication.material_id == material.id,
                Publication.platform == platform.value,
            )
        )
        if existing is not None:
            # повторный publish той же площадки — переиспользуем строку, а не плодим дубли
            existing.status = PublicationStatus.PENDING.value
            existing.error = None
            existing.external_id = None
            existing.published_at = None
            pub = existing
        else:
            pub = Publication(
                material_id=material.id,
                platform=platform.value,
                status=PublicationStatus.PENDING.value,
            )
            db.add(pub)
        pubs.append(pub)
    await db.flush()

    ok = 0
    for pub in pubs:
        try:
            publisher = social.get_publisher(pub.platform)
            external_id = await publisher.publish(material, Platform(pub.platform))
            pub.status = PublicationStatus.PUBLISHED.value
            pub.external_id = str(external_id)[:255] if external_id else None
            pub.published_at = utcnow()
            ok += 1
        except Exception as exc:  # noqa: BLE001 — фиксируем ошибку площадки
            pub.status = PublicationStatus.FAILED.value
            pub.error = str(exc)[:4000]

    if ok == len(pubs):
        material.status = ContentStatus.PUBLISHED.value
    elif ok > 0:
        material.status = PARTIAL_STATUS

    await db.commit()
    await db.refresh(material)
    return PublishResult(
        material=ContentMaterialOut.model_validate(material),
        publications=[PublicationOut.model_validate(p) for p in pubs],
    )


@router.post("/{material_id}/retry", response_model=PublishResult)
async def retry_material(
    material_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
):
    material = await _get_material(db, device.id, material_id)
    if material is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Контент не найден")

    failed = list(
        (
            await db.scalars(
                select(Publication).where(
                    Publication.material_id == material_id,
                    Publication.status == PublicationStatus.FAILED.value,
                )
            )
        ).all()
    )
    if not failed:
        raise HTTPException(status.HTTP_409_CONFLICT, "Нет неудачных публикаций для повтора")

    for pub in failed:
        try:
            publisher = social.get_publisher(pub.platform)
            external_id = await publisher.publish(material, Platform(pub.platform))
            pub.status = PublicationStatus.PUBLISHED.value
            pub.external_id = str(external_id)[:255] if external_id else None
            pub.published_at = utcnow()
        except Exception as exc:  # noqa: BLE001 — фиксируем ошибку площадки
            pub.status = PublicationStatus.FAILED.value
            pub.error = str(exc)[:4000]

    all_pubs = list(
        (
            await db.scalars(
                select(Publication).where(Publication.material_id == material_id)
            )
        ).all()
    )
    if all_pubs and all(p.status == PublicationStatus.PUBLISHED.value for p in all_pubs):
        material.status = ContentStatus.PUBLISHED.value
    elif any(p.status == PublicationStatus.PUBLISHED.value for p in all_pubs):
        material.status = PARTIAL_STATUS

    await db.commit()
    await db.refresh(material)
    return PublishResult(
        material=ContentMaterialOut.model_validate(material),
        publications=[PublicationOut.model_validate(p) for p in failed],
    )
