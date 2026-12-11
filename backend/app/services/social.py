"""Порты публикации на площадки (SITE/VK/OK/MAX).

- ``SocialPublisher`` — протокол адаптера публикации.
- ``get_publisher(platform)`` — реестр адаптеров.
- SITE делегирует в ``services/site.py``; VK/OK/MAX — заглушки.
"""
from __future__ import annotations

from typing import Protocol

import httpx

from app.models import ContentMaterial, Platform
from app.services.site import build_site_publisher

FilesMap = dict[str, list[tuple[str, bytes, str]]] | None


class SocialPublisher(Protocol):
    async def publish(
        self, material: ContentMaterial, platform: Platform, files: FilesMap = None
    ) -> str:
        """Опубликовать материал на площадке; вернуть external_id."""


class SitePublisherAdapter:
    def __init__(self) -> None:
        self._site = build_site_publisher()

    async def publish(
        self, material: ContentMaterial, platform: Platform, files: FilesMap = None
    ) -> str:
        return await self._site.publish(material, files)


class VKPublisher:
    """Публикация во ВКонтакте через API wall.post (токен организации)."""

    async def publish(
        self, material: ContentMaterial, platform: Platform, files: FilesMap = None
    ) -> str:
        from app.config import settings

        token = settings.vk_access_token
        group_id = settings.vk_group_id
        if not token or not group_id:
            raise RuntimeError("VK не настроен: укажите VK_ACCESS_TOKEN и VK_GROUP_ID")

        text = material.preview or ""
        if material.body and material.body.strip():
            text = f"{text}\n\n{material.body}" if text else material.body
        text = text.strip() or (material.title or "").strip()
        if not text:
            raise RuntimeError("Нет текста для публикации в VK")

        async with httpx.AsyncClient(timeout=30.0) as client:
            resp = await client.post(
                "https://api.vk.com/method/wall.post",
                data={
                    "access_token": token,
                    "owner_id": group_id,
                    "message": text[:4000],
                    "v": settings.vk_api_version,
                },
            )
            resp.raise_for_status()
            data = resp.json()

        if "error" in data:
            err = data["error"]
            raise RuntimeError(f"VK error {err.get('error_code')}: {err.get('error_msg')}")
        return f"vk-{data.get('response', {}).get('post_id')}"


class OKPublisher:
    async def publish(
        self, material: ContentMaterial, platform: Platform, files: FilesMap = None
    ) -> str:
        raise NotImplementedError(
            "Публикация в Одноклассниках (OK) ещё не реализована — заглушка"
        )


class MAXPublisher:
    async def publish(
        self, material: ContentMaterial, platform: Platform, files: FilesMap = None
    ) -> str:
        raise NotImplementedError(
            "Публикация в MAX ещё не реализована — заглушка"
        )


_REGISTRY: dict[str, SocialPublisher] = {
    Platform.SITE.value: SitePublisherAdapter(),
    Platform.VK.value: VKPublisher(),
    Platform.OK.value: OKPublisher(),
    Platform.MAX.value: MAXPublisher(),
}


def get_publisher(platform: Platform | str) -> SocialPublisher:
    key = platform.value if isinstance(platform, Platform) else str(platform)
    try:
        key = Platform(key).value
    except ValueError:
        raise KeyError(f"Неизвестная площадка публикации: {key!r}") from None
    publisher = _REGISTRY.get(key)
    if publisher is None:
        raise KeyError(f"Площадка публикации не поддерживается: {key!r}")
    return publisher
