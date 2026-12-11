from __future__ import annotations

import enum
import time
import uuid
from datetime import datetime, timezone

from sqlalchemy import JSON, BigInteger, Boolean, DateTime, ForeignKey, Integer, LargeBinary, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from app.database import Base


def uuid7() -> str:
    """UUID v7 — сортируемый по времени идентификатор."""
    ts = int(time.time() * 1000) & ((1 << 48) - 1)
    b = bytearray(uuid.uuid4().bytes)
    b[0:6] = ts.to_bytes(6, "big")
    b[6] = (b[6] & 0x0F) | 0x70
    b[8] = (b[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(b)))


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


# ---- Перечисления (канонические значения из глоссария) ----

class EventType(str, enum.Enum):
    EVENT = "EVENT"; TASK = "TASK"; REMINDER = "REMINDER"; BIRTHDAY = "BIRTHDAY"


class ContentType(str, enum.Enum):
    NEWS = "NEWS"; EVENT = "EVENT"; PROJECT = "PROJECT"
    SUPPORT_MEASURE = "SUPPORT_MEASURE"; TEAM_MEMBER = "TEAM_MEMBER"


class ContentStatus(str, enum.Enum):
    DRAFT = "DRAFT"; ON_APPROVAL = "ON_APPROVAL"; APPROVED = "APPROVED"
    REJECTED = "REJECTED"; PUBLISHED = "PUBLISHED"; PARTIAL = "PARTIAL"


class ApprovalDecision(str, enum.Enum):
    APPROVE = "APPROVE"; REJECT = "REJECT"


class Platform(str, enum.Enum):
    SITE = "SITE"; VK = "VK"; OK = "OK"; MAX = "MAX"


class PublicationStatus(str, enum.Enum):
    PENDING = "PENDING"; PUBLISHED = "PUBLISHED"; FAILED = "FAILED"


class MessageRole(str, enum.Enum):
    USER = "USER"; ASSISTANT = "ASSISTANT"; SYSTEM = "SYSTEM"


class MemoryKind(str, enum.Enum):
    DAILY_SUMMARY = "DAILY_SUMMARY"; FACT = "FACT"; AGREEMENT = "AGREEMENT"


class OutboxJobType(str, enum.Enum):
    CONTENT_GENERATION = "CONTENT_GENERATION"; PUBLICATION = "PUBLICATION"
    DAILY_SUMMARY = "DAILY_SUMMARY"; SYNC = "SYNC"


class OutboxJobStatus(str, enum.Enum):
    PENDING = "PENDING"; RUNNING = "RUNNING"; SUCCEEDED = "SUCCEEDED"; FAILED = "FAILED"


class FeatureCategory(str, enum.Enum):
    BUG = "BUG"; FEATURE = "FEATURE"


# ---- Миксины ----

class TimestampMixin:
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)


# ---- Таблицы ----

class Device(Base, TimestampMixin):
    __tablename__ = "devices"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    name: Mapped[str | None] = mapped_column(String(120))
    push_token: Mapped[str | None] = mapped_column(String(255))
    last_seen_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class CalendarEvent(Base, TimestampMixin):
    __tablename__ = "calendar_events"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    type: Mapped[str] = mapped_column(String(20))
    title: Mapped[str] = mapped_column(String(255))
    description: Mapped[str | None] = mapped_column(Text)
    start_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), index=True)
    end_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    all_day: Mapped[bool] = mapped_column(Boolean, default=False, server_default="0")
    location: Mapped[str | None] = mapped_column(String(255))
    recurrence_rule: Mapped[str | None] = mapped_column(String(64))
    reminder_minutes: Mapped[int | None] = mapped_column(Integer)
    notified: Mapped[bool] = mapped_column(Boolean, default=False, server_default="0")
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class ContentMaterial(Base, TimestampMixin):
    __tablename__ = "content_materials"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    type: Mapped[str] = mapped_column(String(30))
    status: Mapped[str] = mapped_column(String(20), default=ContentStatus.DRAFT.value, server_default="DRAFT", index=True)
    title: Mapped[str] = mapped_column(String(255))
    preview: Mapped[str | None] = mapped_column(Text)
    body: Mapped[str | None] = mapped_column(Text)
    fields: Mapped[dict | None] = mapped_column(JSON)  # тип-специфичные поля
    source: Mapped[str] = mapped_column(String(20), default="manual", server_default="manual")


class Approval(Base):
    __tablename__ = "approvals"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    material_id: Mapped[str] = mapped_column(ForeignKey("content_materials.id"), index=True)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    decision: Mapped[str] = mapped_column(String(20))
    comment: Mapped[str | None] = mapped_column(Text)
    decided_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class Publication(Base):
    __tablename__ = "publications"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    material_id: Mapped[str] = mapped_column(ForeignKey("content_materials.id"), index=True)
    platform: Mapped[str] = mapped_column(String(10))
    status: Mapped[str] = mapped_column(String(20), default=PublicationStatus.PENDING.value, server_default="PENDING")
    adapted_text: Mapped[str | None] = mapped_column(Text)
    external_id: Mapped[str | None] = mapped_column(String(255))
    error: Mapped[str | None] = mapped_column(Text)
    published_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ContentMedia(Base):
    """Медиа-файлы контента (обложка/галерея/PDF/фото) для публикации на сайт.

    Храним НЕ шифрованные байты (в отличие от личных документов): эти файлы уходят
    на публичный сайт. ``field`` — имя поля multipart из контракта (image/images/document/photo).
    """
    __tablename__ = "content_media"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    material_id: Mapped[str] = mapped_column(ForeignKey("content_materials.id"), index=True)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    field: Mapped[str] = mapped_column(String(20))
    name: Mapped[str] = mapped_column(String(255))
    mime_type: Mapped[str] = mapped_column(String(100), default="application/octet-stream")
    size: Mapped[int] = mapped_column(BigInteger, default=0)
    storage_ref: Mapped[str] = mapped_column(String(36))  # uuid файла на диске
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class Secret(Base, TimestampMixin):
    """Нулевое разглашение: сервер хранит только шифрблок (ciphertext+iv+tag), без ключей."""
    __tablename__ = "secrets"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    name: Mapped[str] = mapped_column(String(255))
    ciphertext: Mapped[bytes] = mapped_column(LargeBinary)
    iv: Mapped[bytes] = mapped_column(LargeBinary)
    tag: Mapped[bytes] = mapped_column(LargeBinary)
    kdf_params: Mapped[dict | None] = mapped_column(JSON)
    version: Mapped[int] = mapped_column(Integer, default=1, server_default="1")


class StoredFile(Base, TimestampMixin):
    """Метаданные документа; сам файл хранится в uploads/ (личные — зашифрованы клиентом)."""
    __tablename__ = "stored_files"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    name: Mapped[str] = mapped_column(String(255))
    size: Mapped[int] = mapped_column(Integer)
    mime_type: Mapped[str | None] = mapped_column(String(120))
    checksum: Mapped[str | None] = mapped_column(String(64))
    storage_ref: Mapped[str] = mapped_column(String(255))  # ключ объекта (шифрблоб / plain)
    scope: Mapped[str] = mapped_column(String(20), default="PERSONAL", server_default="PERSONAL")


class ContactBackup(Base, TimestampMixin):
    """Шифрованный на устройстве бэкап контактов (нулевое разглашение)."""
    __tablename__ = "contact_backups"
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), primary_key=True)
    ciphertext: Mapped[bytes] = mapped_column(LargeBinary)
    iv: Mapped[bytes] = mapped_column(LargeBinary)
    tag: Mapped[bytes] = mapped_column(LargeBinary)
    checksum: Mapped[str | None] = mapped_column(String(64))


class Conversation(Base):
    __tablename__ = "conversations"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    ended_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    summary: Mapped[str | None] = mapped_column(Text)


class Message(Base):
    __tablename__ = "messages"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    conversation_id: Mapped[str] = mapped_column(ForeignKey("conversations.id"), index=True)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    role: Mapped[str] = mapped_column(String(12))
    content: Mapped[str] = mapped_column(Text)
    attachments: Mapped[list | None] = mapped_column(JSON)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class MemoryEntry(Base):
    __tablename__ = "memory_entries"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    kind: Mapped[str] = mapped_column(String(20))
    content: Mapped[str] = mapped_column(Text)
    occurred_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class Setting(Base):
    __tablename__ = "settings"
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), primary_key=True)
    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    value: Mapped[str] = mapped_column(Text)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)


class SyncState(Base):
    __tablename__ = "sync_states"
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), primary_key=True)
    entity: Mapped[str] = mapped_column(String(40), primary_key=True)
    cursor: Mapped[str | None] = mapped_column(String(64))
    last_sync_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class SyncTombstone(Base):
    """Записи об удалённых сущностях для курсорной синхронизации (B-С1).

    Нужны для сущностей с жёстким удалением (content): sync должен узнать,
    что запись исчезла, и удалить её на клиенте.
    """
    __tablename__ = "sync_tombstones"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    entity: Mapped[str] = mapped_column(String(40), index=True)
    entity_id: Mapped[str] = mapped_column(String(36), index=True)
    deleted_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow, index=True)


class IdempotencyKey(Base):
    __tablename__ = "idempotency_keys"
    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    request_hash: Mapped[str] = mapped_column(String(64))
    response: Mapped[dict | None] = mapped_column(JSON)
    status_code: Mapped[int] = mapped_column(Integer, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class OutboxJob(Base):
    __tablename__ = "outbox_jobs"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    type: Mapped[str] = mapped_column(String(30))
    status: Mapped[str] = mapped_column(String(20), default=OutboxJobStatus.PENDING.value, server_default="PENDING", index=True)
    payload: Mapped[dict | None] = mapped_column(JSON)
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow, index=True)
    attempts: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    last_error: Mapped[str | None] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class FeatureRequest(Base):
    __tablename__ = "feature_requests"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=uuid7)
    device_id: Mapped[str] = mapped_column(ForeignKey("devices.id"), index=True)
    category: Mapped[str] = mapped_column(String(10))
    title: Mapped[str] = mapped_column(String(255))
    description: Mapped[str | None] = mapped_column(Text)
    status: Mapped[str] = mapped_column(String(20), default="NEW", server_default="NEW")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
