"""HTTP-адаптер к существующему Django-сайту (контракт docs/contract.md).

Публикация контента по multipart/form-data: текстовые поля + файлы.
Авторизация: заголовок ``Authorization: Bearer <SITE_API_KEY>``.
"""
from __future__ import annotations

from typing import Any

import httpx

from app.config import settings
from app.models import ContentMaterial, ContentType


class SitePublishError(Exception):
    """Ошибка публикации на сайт."""


FileLike = tuple[str, bytes, str]  # (filename, content, content_type)
FilesMap = dict[str, list[FileLike]] | None

# Внутреннее имя медиа-поля → имя файлового поля на сайте (Django-модели).
# У News обложка называется `news_images`, а не `image` (галерея остаётся `images`).
SITE_FILE_FIELD_MAP: dict[str, dict[str, str]] = {
    ContentType.NEWS.value: {"image": "news_images"},
}


def remap_file_fields(content_type: str, files: FilesMap) -> FilesMap:
    """Переименовывает ключи медиа-полей под имена полей сайта (для данного типа)."""
    if not files:
        return None
    mapping = SITE_FILE_FIELD_MAP.get(content_type)
    if not mapping:
        return files
    return {mapping.get(field, field): items for field, items in files.items()}


class SitePublisher:
    def __init__(self, base_url: str, api_key: str, timeout: float = 30.0) -> None:
        self.base_url = (base_url or "").rstrip("/")
        self.api_key = api_key
        headers = {"Authorization": f"Bearer {api_key}"} if api_key else {}
        self._client = httpx.AsyncClient(
            base_url=self.base_url, timeout=timeout, headers=headers
        )

    async def aclose(self) -> None:
        await self._client.aclose()

    # ---- внутренние помощники ----

    def _check(self) -> None:
        if not self.base_url or not self.api_key:
            raise SitePublishError(
                "Сайт не настроен: укажите SITE_API_URL и SITE_API_KEY"
            )

    @staticmethod
    def _flatten(files: FilesMap) -> list[tuple[str, FileLike]] | None:
        if not files:
            return None
        out: list[tuple[str, FileLike]] = []
        for field, items in files.items():
            for item in items:
                out.append((field, item))
        return out

    @staticmethod
    def _f(fields: dict | None, key: str, default: Any = "") -> Any:
        if not fields:
            return default
        value = fields.get(key)
        return default if value is None else value

    async def _post(
        self, path: str, data: dict[str, Any], files: FilesMap = None
    ) -> dict:
        self._check()
        try:
            resp = await self._client.post(
                path, data=data, files=self._flatten(files)
            )
        except httpx.HTTPError as exc:
            raise SitePublishError(f"Ошибка соединения с сайтом: {exc}") from exc
        if resp.status_code >= 400:
            raise SitePublishError(
                f"Сайт вернул HTTP {resp.status_code}: {resp.text[:400]}"
            )
        try:
            payload = resp.json()
        except ValueError:
            payload = {}
        if payload.get("ok") is False:
            raise SitePublishError(
                f"Сайт отклонил публикацию: {payload.get('error', 'unknown')}"
            )
        return payload

    # ---- диспетчер по типу контента ----

    async def publish(self, material: ContentMaterial, files: FilesMap = None) -> str:
        handlers: dict[str, Any] = {
            ContentType.NEWS.value: self.publish_news,
            ContentType.EVENT.value: self.publish_event,
            ContentType.PROJECT.value: self.publish_project,
            ContentType.SUPPORT_MEASURE.value: self.publish_support_measure,
            ContentType.TEAM_MEMBER.value: self.publish_team_member,
        }
        handler = handlers.get(material.type)
        if handler is None:
            raise SitePublishError(
                f"Тип контента {material.type} нельзя публиковать на сайт"
            )
        files = remap_file_fields(material.type, files)
        return await handler(material, files)

    # ---- типы контента ----

    async def publish_news(
        self, material: ContentMaterial, files: FilesMap = None
    ) -> str:
        f = material.fields or {}
        data: dict[str, Any] = {
            "title": material.title,
            "content": material.body or "",
        }
        for key in ("vk_video_url", "rutube_iframe"):
            value = self._f(f, key, "")
            if value:
                data[key] = value
        payload = await self._post("/api/news/publish/", data, files)
        return str(payload.get("id", ""))

    async def publish_event(
        self, material: ContentMaterial, files: FilesMap = None
    ) -> str:
        f = material.fields or {}
        data: dict[str, Any] = {
            "title": material.title,
            "description": material.body or "",
            "short_description": material.preview or "",
            "start_date": str(self._f(f, "start_date", "")),
            "end_date": str(self._f(f, "end_date", "")),
            "location": str(self._f(f, "location", "")),
        }
        for key in ("address", "registration_deadline", "rutube_iframe"):
            value = self._f(f, key)
            if value:
                data[key] = str(value)
        if self._f(f, "max_participants", None) is not None:
            data["max_participants"] = str(f.get("max_participants"))
        payload = await self._post("/api/events/", data, files)
        return str(payload.get("id", ""))

    async def publish_project(
        self, material: ContentMaterial, files: FilesMap = None
    ) -> str:
        f = material.fields or {}
        data: dict[str, Any] = {
            "title": material.title,
            "description": material.body or "",
            "start_date": str(self._f(f, "start_date", "")),
        }
        if self._f(f, "end_date", ""):
            data["end_date"] = str(f.get("end_date"))
        data["is_active"] = "false" if self._f(f, "is_active", True) is False else "true"
        payload = await self._post("/api/projects/", data, files)
        return str(payload.get("id", ""))

    async def publish_support_measure(
        self, material: ContentMaterial, files: FilesMap = None
    ) -> str:
        data: dict[str, Any] = {
            "title": material.title,
            "description": material.body or "",
        }
        payload = await self._post("/api/support-measures/", data, files)
        return str(payload.get("id", ""))

    async def publish_team_member(
        self, material: ContentMaterial, files: FilesMap = None
    ) -> str:
        f = material.fields or {}
        data: dict[str, Any] = {
            "full_name": material.title,
            "position": str(self._f(f, "position", "")),
            "description": material.body or "",
            "member_type": str(self._f(f, "member_type", "employee")),
        }
        if self._f(f, "website", ""):
            data["website"] = str(f.get("website"))
        if self._f(f, "order", None) is not None:
            data["order"] = str(f.get("order"))
        payload = await self._post("/api/team/", data, files)
        return str(payload.get("id", ""))


# Синглтон-фабрика для социального реестра (см. services/social.py).
def build_site_publisher() -> SitePublisher:
    return SitePublisher(settings.site_api_url, settings.site_api_key)
