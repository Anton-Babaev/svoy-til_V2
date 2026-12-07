"""Интеграция Yandex SpeechKit (STT v3 / TTS v3) через REST.

Сервер вызывает SpeechKit только при настроенных SPEECHKIT_API_KEY и SPEECHKIT_FOLDER_ID;
иначе поднимается ``SpeechError`` — платные API без ключа не расходуются.

ВСЕ ошибки взаимодействия (сетевые и HTTP-статусы) приводятся к ``SpeechError`` —
роутеры отвечают на них 503, а не 500 (B-П1).
"""
from __future__ import annotations

import json

import httpx

from app.config import settings

STT_URL = "https://stt.api.cloud.yandex.net/speech/v3/stt:recognize"
TTS_URL = "https://tts.api.cloud.yandex.net/tts/v3/tts:synthesize"


class SpeechError(RuntimeError):
    """SpeechKit не настроен, недоступен или вернул ошибку."""


def _auth_headers() -> dict[str, str]:
    return {"Authorization": f"Api-Key {settings.speechkit_api_key}"}


def _body_excerpt(resp: httpx.Response) -> str:
    """Короткая выжимка тела ответа Yandex (JSON или текст) для диагностики."""
    try:
        data = resp.json()
    except ValueError:
        return resp.text[:300].strip()
    if isinstance(data, dict):
        # Формат ошибок Yandex Cloud: {"code": ..., "message": ...}
        parts = [str(data.get("code") or ""), str(data.get("message") or "")]
        text = " ".join(p for p in parts if p)
        if text:
            return text[:300]
    return json.dumps(data, ensure_ascii=False)[:300]


async def _post(what: str, url: str, *, params=None, headers=None, content=None, body=None) -> httpx.Response:
    """POST в SpeechKit; сетевые и HTTP-ошибки маппятся в SpeechError."""
    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            resp = await client.post(url, params=params, headers=headers, content=content, json=body)
    except httpx.HTTPError as exc:
        raise SpeechError(f"{what}: ошибка сети при обращении к SpeechKit ({exc})") from exc
    if resp.status_code != 200:
        raise SpeechError(f"{what}: SpeechKit вернул HTTP {resp.status_code} — {_body_excerpt(resp)}")
    return resp


async def transcribe(audio: bytes, mime: str = "audio/x-wav") -> str:
    """Распознать речь (STT v3). Возвращает текст."""
    if not settings.speechkit_api_key or not settings.speechkit_folder_id:
        raise SpeechError("SpeechKit не настроен (SPEECHKIT_API_KEY/SPEECHKIT_FOLDER_ID)")
    resp = await _post(
        "STT",
        STT_URL,
        params={"folderId": settings.speechkit_folder_id, "format": "json"},
        headers=_auth_headers(),
        content=audio,
    )
    return _parse_stt_json(resp.text)


def _parse_stt_json(raw: str) -> str:
    parts: list[str] = []
    for line in raw.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            continue
        for chunk in obj.get("chunks", []):
            for alt in chunk.get("alternatives", []):
                if alt.get("text"):
                    parts.append(alt["text"])
        for alt in obj.get("alternatives", []):
            if alt.get("text"):
                parts.append(alt["text"])
    return " ".join(parts).strip()


async def synthesize(text: str, voice: str = "zahar") -> bytes:
    """Синтез речи (TTS v3). Возвращает аудио (mp3)."""
    if not settings.speechkit_api_key or not settings.speechkit_folder_id:
        raise SpeechError("SpeechKit не настроен (SPEECHKIT_API_KEY/SPEECHKIT_FOLDER_ID)")
    resp = await _post(
        "TTS",
        TTS_URL,
        headers=_auth_headers(),
        body={
            "text": text,
            "voice": voice,
            "format": "mp3",
            "folderId": settings.speechkit_folder_id,
        },
    )
    return resp.content
