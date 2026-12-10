"""Простой rate-limiter со скользящим окном (in-memory).

Подходит для одного процесса (uvicorn, 1 worker). Для продакшена за nginx
используйте ``limit_req`` (см. deploy/nginx.conf) или Redis-бэкенд —
in-memory-лимитер сбрасывается при рестарте и не работает на нескольких воркерах.
"""
from __future__ import annotations

import time
from collections import defaultdict, deque


class SlidingWindowLimiter:
    def __init__(self) -> None:
        self._events: dict[str, deque[float]] = defaultdict(deque)

    def allow(self, key: str, limit: int, window: float) -> bool:
        """Разрешить событие? Возвращает False при превышении лимита."""
        now = time.monotonic()
        q = self._events[key]
        while q and now - q[0] > window:
            q.popleft()
        if len(q) >= limit:
            return False
        q.append(now)
        return True

    def reset(self, key: str | None = None) -> None:
        """Сброс (всех ключей или одного) — используется в тестах и при ротации."""
        if key is None:
            self._events.clear()
        else:
            self._events.pop(key, None)


# 5 попыток регистрации в минуту с одного IP (защита от brute-force кода регистрации).
register_limiter = SlidingWindowLimiter()
# 30 команд ИИ-ассистента в минуту с одного устройства (защита бюджета LLM).
command_limiter = SlidingWindowLimiter()
# 20 вызовов платного SpeechKit (STT/TTS суммарно) в минуту с одного устройства (B-В4).
speech_limiter = SlidingWindowLimiter()
# 6 диагностических отчётов в минуту с устройства (защита от спама файлами).
diagnostics_limiter = SlidingWindowLimiter()
# 10 загрузок документов для извлечения текста в минуту с устройства.
file_limiter = SlidingWindowLimiter()
