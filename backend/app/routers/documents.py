"""Роутер документов (нулевое разглашение).

Клиент загружает УЖЕ зашифрованный файл (шифрблоб). Сервер не видит открытый
текст и не хранит ключей: он сохраняет байты шифрблобa на диск в локальное
хранилище `uploads/` под UUID-именем и хранит в БД только метаданные
(name / size / mime_type / checksum / storage_ref). Все операции строго
ограничены `device_id` авторизованного устройства.
"""

from __future__ import annotations

import os
from pathlib import Path

from fastapi import APIRouter, Depends, File, Form, HTTPException, Response, UploadFile, status
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_device
from app.models import Device, StoredFile, uuid7
from app.schemas import FileMetaOut
from app.services.crypto import is_valid_uuid, new_sha256

router = APIRouter(prefix="/files", tags=["files"])

# Локальное хранилище шифрблобов: <backend>/uploads (переопределяется через env).
UPLOAD_DIR = Path(os.environ.get("UPLOAD_DIR", Path(__file__).resolve().parents[2] / "uploads"))
MAX_FILE_SIZE = int(os.environ.get("MAX_FILE_SIZE", 50 * 1024 * 1024))  # 50 МБ по умолчанию
CHUNK_SIZE = 1024 * 1024  # 1 МБ

DEFAULT_LIMIT = 50
MAX_LIMIT = 100


class FileListOut(BaseModel):
    items: list[FileMetaOut]
    next_cursor: str | None = None


def _require_uuid(value: str, field: str) -> None:
    if not is_valid_uuid(value):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, f"Неверный формат {field}")


def _blob_path(storage_ref: str) -> Path:
    # storage_ref — строго uuid, подставляем его напрямую (защита от path traversal).
    return UPLOAD_DIR / storage_ref


async def _get_owned_file(db: AsyncSession, file_id: str, device: Device) -> StoredFile:
    record = await db.scalar(
        select(StoredFile).where(StoredFile.id == file_id, StoredFile.device_id == device.id)
    )
    if record is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Файл не найден")
    return record


def _to_meta(record: StoredFile) -> FileMetaOut:
    return FileMetaOut(
        id=record.id,
        name=record.name,
        size=record.size,
        mime_type=record.mime_type,
        checksum=record.checksum,
        scope=record.scope,
        created_at=record.created_at,
        updated_at=record.updated_at,
    )


@router.post("", response_model=FileMetaOut, status_code=status.HTTP_201_CREATED)
async def upload_file(
    name: str = Form(..., min_length=1, max_length=255),
    file: UploadFile = File(...),
    scope: str = Form(default="PERSONAL"),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FileMetaOut:
    clean_name = name.strip()
    if not clean_name:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Имя файла не может быть пустым")
    scope = scope.upper() if scope.upper() in ("PERSONAL", "SHARED") else "PERSONAL"

    # storage_ref и id — это UUID v7; имя файла на диске строго uuid (без расширения).
    file_id = uuid7()
    storage_path = _blob_path(file_id)
    UPLOAD_DIR.mkdir(parents=True, exist_ok=True)

    hasher = new_sha256()
    size = 0
    try:
        with storage_path.open("wb") as out:
            while True:
                chunk = await file.read(CHUNK_SIZE)
                if not chunk:
                    break
                size += len(chunk)
                if size > MAX_FILE_SIZE:
                    raise HTTPException(
                        status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                        f"Файл превышает лимит {MAX_FILE_SIZE // (1024 * 1024)} МБ",
                    )
                hasher.update(chunk)
                out.write(chunk)
    except Exception:
        storage_path.unlink(missing_ok=True)
        raise

    if size == 0:
        storage_path.unlink(missing_ok=True)
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Пустой файл")

    record = StoredFile(
        id=file_id,
        device_id=device.id,
        name=clean_name,
        size=size,
        mime_type=file.content_type or "application/octet-stream",
        checksum=hasher.hexdigest(),
        storage_ref=file_id,
        scope=scope,
    )
    db.add(record)
    try:
        await db.commit()
    except Exception:
        storage_path.unlink(missing_ok=True)
        raise
    await db.refresh(record)
    return _to_meta(record)


@router.get("", response_model=FileListOut)
async def list_files(
    cursor: str | None = None,
    limit: int = DEFAULT_LIMIT,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FileListOut:
    limit = max(1, min(limit, MAX_LIMIT))
    stmt = select(StoredFile).where(StoredFile.device_id == device.id)
    if cursor:
        _require_uuid(cursor, "cursor")
        stmt = stmt.where(StoredFile.id < cursor)
    stmt = stmt.order_by(StoredFile.id.desc()).limit(limit + 1)
    rows = (await db.scalars(stmt)).all()
    has_more = len(rows) > limit
    page = rows[:limit]
    return FileListOut(
        items=[_to_meta(r) for r in page],
        next_cursor=page[-1].id if (has_more and page) else None,
    )


@router.get("/{file_id}")
async def download_file(
    file_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FileResponse:
    _require_uuid(file_id, "file_id")
    record = await _get_owned_file(db, file_id, device)
    path = _blob_path(record.storage_ref)
    if not path.is_file():
        raise HTTPException(status.HTTP_500_INTERNAL_SERVER_ERROR, "Шифрблоб не найден в хранилище")
    # Возвращаем байты шифрблобa как octet-stream; расшифровка — на устройстве.
    return FileResponse(
        path,
        media_type="application/octet-stream",
        filename=record.name or file_id,
    )


@router.delete("/{file_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_file(
    file_id: str,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> Response:
    _require_uuid(file_id, "file_id")
    record = await _get_owned_file(db, file_id, device)
    path = _blob_path(record.storage_ref)
    await db.delete(record)
    await db.commit()
    # Метка в БД уже удалена; удаляем блоб на диске (orphan-файл безопасен для GC).
    path.unlink(missing_ok=True)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


class RenameRequest(BaseModel):
    name: str = Field(min_length=1, max_length=255)


@router.patch("/{file_id}", response_model=FileMetaOut)
async def rename_file(
    file_id: str,
    body: RenameRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> FileMetaOut:
    _require_uuid(file_id, "file_id")
    record = await _get_owned_file(db, file_id, device)
    clean = body.name.strip()
    if not clean:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Имя файла не может быть пустым")
    record.name = clean
    await db.commit()
    await db.refresh(record)
    return _to_meta(record)
