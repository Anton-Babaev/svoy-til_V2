from __future__ import annotations

from datetime import datetime

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.content_contract import validate_fields
from app.models import (
    ApprovalDecision,
    ContentStatus,
    ContentType,
    EventType,
    FeatureCategory,
    MemoryKind,
    Platform,
)


class ORMModel(BaseModel):
    model_config = ConfigDict(from_attributes=True)


# ---- auth ----

class RegisterRequest(BaseModel):
    name: str | None = None
    registration_code: str


class RegisterResponse(BaseModel):
    device_id: str
    token: str


# ---- пагинация ----

class Page(BaseModel):
    items: list
    next_cursor: str | None = None


# ---- calendar ----

class CalendarEventCreate(BaseModel):
    type: EventType
    title: str = Field(min_length=1, max_length=255)
    description: str | None = None
    start_at: datetime
    end_at: datetime | None = None
    all_day: bool = False
    location: str | None = None
    recurrence_rule: str | None = None
    reminder_minutes: int | None = None


class CalendarEventOut(ORMModel):
    id: str
    type: str
    title: str
    description: str | None
    start_at: datetime
    end_at: datetime | None
    all_day: bool
    location: str | None
    recurrence_rule: str | None
    reminder_minutes: int | None
    created_at: datetime
    updated_at: datetime


# ---- content ----

class ContentMaterialCreate(BaseModel):
    type: ContentType
    title: str = Field(min_length=1, max_length=255)
    preview: str | None = None
    body: str | None = None
    fields: dict | None = None
    platforms: list[Platform] = []

    @field_validator("fields")
    @classmethod
    def _validate_fields(cls, v: dict | None, info) -> dict | None:
        """Валидирует тип-специфичные поля по контракту content_contract (единый источник правды)."""
        content_type = info.data.get("type")
        if content_type is not None and v is not None:
            v = validate_fields(content_type.value, v).model_dump(mode="json", exclude_none=True)
        return v


class ContentMaterialOut(ORMModel):
    id: str
    type: str
    status: str
    title: str
    preview: str | None
    body: str | None
    fields: dict | None
    created_at: datetime
    updated_at: datetime


class ApprovalRequest(BaseModel):
    decision: ApprovalDecision
    comment: str | None = None


# ---- secrets (нулевое разглашение: сервер хранит только шифрблок) ----

class SecretUpsert(BaseModel):
    name: str = Field(min_length=1, max_length=255)
    ciphertext: str  # base64
    iv: str          # base64
    tag: str         # base64
    kdf_params: dict | None = None
    version: int = 1


class SecretOut(ORMModel):
    id: str
    name: str
    updated_at: datetime


# ---- documents ----

class FileMetaOut(ORMModel):
    id: str
    name: str
    size: int
    mime_type: str | None
    checksum: str | None
    scope: str | None = "PERSONAL"
    created_at: datetime
    updated_at: datetime


# ---- assistant ----

class CommandRequest(BaseModel):
    text: str = Field(min_length=1, max_length=8000)
    conversation_id: str | None = None


class CommandResponse(BaseModel):
    conversation_id: str
    reply: str
    actions: list[dict] = Field(default_factory=list)  # B-С4: без mutable default


# ---- memory ----

class MemoryEntryCreate(BaseModel):
    kind: MemoryKind
    content: str
    occurred_at: datetime | None = None


class MemoryEntryOut(ORMModel):
    id: str
    kind: str
    content: str
    occurred_at: datetime | None
    created_at: datetime


# ---- feature requests ----

class FeatureRequestCreate(BaseModel):
    category: FeatureCategory
    title: str = Field(min_length=1, max_length=255)
    description: str | None = None


class FeatureRequestOut(ORMModel):
    id: str
    category: str
    title: str
    description: str | None
    status: str
    created_at: datetime


class FeatureRequestUpdate(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=255)
    description: str | None = None
    status: str | None = None


# ---- settings ----

class SettingSet(BaseModel):
    key: str = Field(min_length=1, max_length=64)
    value: str


# ---- contacts backup (нулевое разглашение) ----

class ContactBackupUpsert(BaseModel):
    ciphertext: str  # base64
    iv: str          # base64
    tag: str         # base64
    checksum: str | None = None


class ContactBackupOut(ORMModel):
    ciphertext: str
    iv: str
    tag: str
    checksum: str | None
    updated_at: datetime
