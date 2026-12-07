"""Контракт «типы контента ↔ Django-сайт» (single source of truth).

Назначение: гарантировать, что контент, который приложение создаёт для сайта,
точно соответствует полям админки Django (модели в ``main/models.py``).

Как читать:
- Общие поля (title / preview / body) хранятся на ``ContentMaterial`` и мапятся так:
    * ``title``        → сайт: название (News.title, Event.title, Project.title,
                         SupportMeasure.title, TeamMember.full_name);
    * ``preview``      → сайт: короткое описание (Event.short_description);
    * ``body``         → сайт: содержание/описание (News.content, Event.description,
                         Project.description, SupportMeasure.description,
                         TeamMember.description).
- Тип-специфичные скалярные поля — в ``ContentMaterial.fields`` (JSON). Именно их
  описывают *Fields-модели ниже и валидируют на входе.
- Файлы (обложка/фото/документ/галерея) передаются отдельно multipart-ом и в
  ``fields`` НЕ входят (см. ``FILE_FIELDS_BY_TYPE``).

Источник правды: Django-модели сайта ``svoy_til/main/models.py``.
"""

from __future__ import annotations

from datetime import date, datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class _ContentFields(BaseModel):
    """Базовый класс полей контента: неизвестные поля → ошибка (ловим опечатки)."""

    model_config = ConfigDict(extra="forbid")


# --------------------------------------------------------------------------- #
# 1. Новость → main.News
# --------------------------------------------------------------------------- #

class NewsFields(_ContentFields):
    """Новость (main.News). Скалярные поля сверх title/content."""

    vk_video_url: str | None = Field(
        default=None,
        description="News.vk_video_url — ссылка на видео ВКонтакте",
    )
    rutube_iframe: str | None = Field(
        default=None,
        description="News.rutube_iframe — iframe Rutube (сайт санитизирует)",
    )


# --------------------------------------------------------------------------- #
# 2. Мероприятие → main.Event
# --------------------------------------------------------------------------- #

class EventFields(_ContentFields):
    """Мероприятие (main.Event). Скалярные поля сверх title/description/short_description."""

    start_date: datetime = Field(description="Event.start_date — дата и время начала")
    end_date: datetime = Field(description="Event.end_date — дата и время окончания")
    location: str = Field(max_length=255, description="Event.location — место проведения")
    address: str = Field(default="", max_length=500, description="Event.address — адрес")
    registration_deadline: datetime | None = Field(
        default=None, description="Event.registration_deadline — крайний срок регистрации"
    )
    max_participants: int = Field(
        default=0, ge=0, description="Event.max_participants — 0 = без ограничений"
    )
    rutube_iframe: str | None = Field(default=None, description="Event.rutube_iframe")


# --------------------------------------------------------------------------- #
# 3. Проект → main.Project
# --------------------------------------------------------------------------- #

class ProjectFields(_ContentFields):
    """Проект (main.Project). Скалярные поля сверх title/description."""

    start_date: date = Field(description="Project.start_date — дата начала")
    end_date: date | None = Field(default=None, description="Project.end_date — дата окончания")
    is_active: bool = Field(default=True, description="Project.is_active")


# --------------------------------------------------------------------------- #
# 4. Мера поддержки → main.SupportMeasure
# --------------------------------------------------------------------------- #

class SupportMeasureFields(_ContentFields):
    """Мера поддержки (main.SupportMeasure). Дополнительных скалярных полей нет —
    только title + description + файлы (image/document/images)."""


# --------------------------------------------------------------------------- #
# 5. Структура → main.TeamMember
# --------------------------------------------------------------------------- #

class TeamMemberFields(_ContentFields):
    """Сотрудник/партнёр (main.TeamMember). Скалярные поля сверх full_name/description."""

    member_type: Literal["employee", "partner"] = Field(
        default="employee", description="TeamMember.member_type"
    )
    position: str = Field(max_length=255, description="TeamMember.position — должность")
    website: str | None = Field(default=None, description="TeamMember.website — URL")
    order: int = Field(default=0, ge=0, description="TeamMember.order — порядок отображения")


# --------------------------------------------------------------------------- #
# Сопоставление «тип → схема» + валидация
# --------------------------------------------------------------------------- #

CONTENT_FIELDS_BY_TYPE: dict[str, type[BaseModel]] = {
    "NEWS": NewsFields,
    "EVENT": EventFields,
    "PROJECT": ProjectFields,
    "SUPPORT_MEASURE": SupportMeasureFields,
    "TEAM_MEMBER": TeamMemberFields,
}

# Файловые поля (multipart, НЕ в fields JSON).
FILE_FIELDS_BY_TYPE: dict[str, dict[str, str]] = {
    "NEWS": {"image": "обложка", "images": "галерея (до 4)"},
    "EVENT": {"image": "обложка", "images": "галерея"},
    "PROJECT": {"image": "обложка", "images": "галерея"},
    "SUPPORT_MEASURE": {"image": "обложка", "document": "PDF", "images": "галерея"},
    "TEAM_MEMBER": {"photo": "фото", "images": "галерея"},
}


def fields_model_for(content_type: str) -> type[BaseModel]:
    """Возвращает Pydantic-модель тип-специфичных полей для данного типа контента."""
    try:
        return CONTENT_FIELDS_BY_TYPE[content_type.upper()]
    except KeyError:
        raise ValueError(f"Неизвестный тип контента: {content_type}") from None


def validate_fields(content_type: str, fields: dict | None) -> BaseModel:
    """Валидирует и возвращает нормализованные поля (с дефолтами)."""
    return fields_model_for(content_type).model_validate(fields or {})


# Тип-алиас для ContentMaterialCreate.fields (дискриминированный союз).
ContentFields = (
    NewsFields | EventFields | ProjectFields | SupportMeasureFields | TeamMemberFields
)
