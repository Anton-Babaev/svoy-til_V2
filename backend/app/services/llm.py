from __future__ import annotations

import asyncio
from collections.abc import Awaitable, Callable
from typing import Any

import httpx
import structlog

from app.config import settings

log = structlog.get_logger()

# DeepSeek (OpenAI-совместимый) использует те же окончания путей.
CHAT_COMPLETIONS_PATH = "/chat/completions"


class DeepSeekError(Exception):
    """Базовая ошибка взаимодействия с DeepSeek API."""

    def __init__(self, message: str, *, status_code: int | None = None) -> None:
        super().__init__(message)
        self.message = message
        self.status_code = status_code


class DeepSeekAuthError(DeepSeekError):
    """Ошибка авторизации — повторять бессмысленно."""


class DeepSeekRateLimitError(DeepSeekError):
    """Превышен лимит — можно повторить с откатом."""


class DeepSeekServerError(DeepSeekError):
    """Ошибка сервера — можно повторить с откатом."""


class DeepSeekTimeoutError(DeepSeekError):
    """Таймаут сети — можно повторить с откатом."""


# Только временные/транзиентные ошибки допускают повтор. Ошибки аутентификации,
# валидации и прочие 4xx повторять нельзя (могут быть не идемпотентными).
_RETRYABLE = (DeepSeekRateLimitError, DeepSeekServerError, DeepSeekTimeoutError)


async def with_retry(
    coro_factory: Callable[[], Awaitable[Any]],
    *,
    retries: int = 3,
    base_delay: float = 0.5,
) -> Any:
    """Повторяет ТОЛЬКО идемпотентный вызов при временных сбоях (429/5xx/таймаут).

    `coro_factory` обязана возвращать новый корутин-объект на каждый вызов —
    корутины в Python одноразовые, переиспользовать их нельзя.
    """
    last: Exception | None = None
    if retries <= 0:
        return await coro_factory()
    for attempt in range(retries):
        try:
            return await coro_factory()
        except _RETRYABLE as exc:
            last = exc
            if attempt == retries - 1:
                break
            delay = base_delay * (2 ** attempt)
            log.warning(
                "deepseek_retry",
                attempt=attempt + 1,
                retries=retries,
                delay=round(delay, 2),
                error=str(exc),
            )
            await asyncio.sleep(delay)
    assert last is not None  # цикл выше гарантирует не-None
    raise last


class DeepSeekClient:
    """Тонкий асинхронный клиент DeepSeek (OpenAI-совместимый API)."""

    def __init__(self) -> None:
        self._client: httpx.AsyncClient | None = None

    def _ensure_client(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            headers = {"Content-Type": "application/json"}
            if settings.deepseek_api_key:
                headers["Authorization"] = f"Bearer {settings.deepseek_api_key}"
            self._client = httpx.AsyncClient(
                base_url=settings.deepseek_base_url.rstrip("/"),
                headers=headers,
                timeout=httpx.Timeout(120.0, connect=15.0),
            )
        return self._client

    async def aclose(self) -> None:
        if self._client is not None and not self._client.is_closed:
            await self._client.aclose()

    async def _post(self, path: str, payload: dict[str, Any]) -> dict[str, Any]:
        client = self._ensure_client()
        try:
            resp = await client.post(path, json=payload)
        except httpx.TimeoutException as exc:
            raise DeepSeekTimeoutError("Таймаут запроса к DeepSeek") from exc
        except httpx.HTTPError as exc:
            raise DeepSeekError(f"Ошибка сети при обращении к DeepSeek: {exc}") from exc

        if resp.status_code == 200:
            try:
                return resp.json()
            except ValueError as exc:
                raise DeepSeekError("Некорректный ответ DeepSeek (не JSON)") from exc

        try:
            data = resp.json()
            err = data.get("error")
            detail = err.get("message") if isinstance(err, dict) else None
        except ValueError:
            detail = None
        message = detail or resp.text[:500] or f"DeepSeek вернул статус {resp.status_code}"

        if resp.status_code in (401, 403):
            raise DeepSeekAuthError(message, status_code=resp.status_code)
        if resp.status_code == 429:
            raise DeepSeekRateLimitError(message, status_code=resp.status_code)
        if resp.status_code >= 500:
            raise DeepSeekServerError(message, status_code=resp.status_code)
        raise DeepSeekError(message, status_code=resp.status_code)

    async def chat(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        max_tokens: int = 1024,
        temperature: float = 0.3,
        **kwargs: Any,
    ) -> dict[str, Any]:
        """Один вызов chat completion (с опциональным function calling)."""
        if not settings.deepseek_api_key:
            raise DeepSeekError("DeepSeek API key не настроен (DEEPSEEK_API_KEY)")

        payload: dict[str, Any] = {
            "model": settings.deepseek_model,
            "messages": messages,
            "max_tokens": max_tokens,
            "temperature": temperature,
            "stream": False,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = kwargs.get("tool_choice", "auto")
        # Всё остальное (top_p, stop и т.п.) пробрасываем как есть, не мутируя kwargs.
        payload.update({k: v for k, v in kwargs.items() if k != "tool_choice"})
        return await self._post(CHAT_COMPLETIONS_PATH, payload)

    async def chat_with_retry(
        self,
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]] | None = None,
        max_tokens: int = 1024,
        temperature: float = 0.3,
        retries: int = 3,
        **kwargs: Any,
    ) -> dict[str, Any]:
        """Идемпотентный вызов chat с повторами при временных сбоях.

        chat-запрос не меняет состояние сервера, поэтому повтор безопасен.
        """
        return await with_retry(
            lambda: self.chat(
                messages,
                tools=tools,
                max_tokens=max_tokens,
                temperature=temperature,
                **kwargs,
            ),
            retries=retries,
        )

    @staticmethod
    def extract_message(data: dict[str, Any]) -> dict[str, Any]:
        """Достаёт message из первого choice ответа chat completion."""
        try:
            return data["choices"][0]["message"]
        except (KeyError, IndexError, TypeError) as exc:
            raise DeepSeekError("Некорректный ответ DeepSeek: отсутствует choices[0].message") from exc


client = DeepSeekClient()
