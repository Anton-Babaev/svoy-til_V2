"""Интеграция Yandex SpeechKit через REST.

ВАЖНО (07.12.2026, B-П1): API v2/v3 недоступны для каталога заказчика
(отвечают HTTP 404), поэтому используется **SpeechKit v1** — проверено на проде
с боевыми ключами: TTS v1 → 200 (mp3), STT v1 (format=lpcm) → 200, распознавание работает.

Форматы v1:
- STT: POST /speech/v1/stt:recognize?folderId=…&lang=ru-RU&format=lpcm&sampleRateHertz=16000,
  тело — RAW PCM 16 кГц/16 бит/моно (WAV-заголовок срезается сервером).
- TTS: POST /speech/v1/tts:synthesize?text=…&voice=…&format=mp3&lang=ru-RU&folderId=…,
  ответ — mp3.

Сервер вызывает SpeechKit только при настроенных SPEECHKIT_API_KEY и SPEECHKIT_FOLDER_ID;
иначе поднимается ``SpeechError`` — платные API без ключа не расходуются.
ВСЕ ошибки взаимодействия (сетевые и HTTP-статусы) приводятся к ``SpeechError`` —
роутеры отвечают на них 503, а не 500.
"""
from __future__ import annotations

import json
import struct

import httpx

from app.config import settings

STT_URL = "https://stt.api.cloud.yandex.net/speech/v1/stt:recognize"
TTS_URL = "https://tts.api.cloud.yandex.net/speech/v1/tts:synthesize"

STT_SAMPLE_RATE_HZ = 16000  # LPCM: 16 кГц, 16 бит, моно — совпадает с записью клиента
MAX_TTS_TEXT = 5000          # лимит длины текста TTS v1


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
        # v1: {"error_code", "error_message"}; Cloud API: {"code", "message"}
        parts = [
            str(data.get("error_code") or ""),
            str(data.get("error_message") or ""),
            str(data.get("code") or ""),
            str(data.get("message") or ""),
        ]
        text = " ".join(p for p in parts if p)
        if text:
            return text[:300]
    return json.dumps(data, ensure_ascii=False)[:300]


async def _post(what: str, url: str, *, params=None, headers=None, content=None) -> httpx.Response:
    """POST в SpeechKit; сетевые и HTTP-ошибки маппятся в SpeechError."""
    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            resp = await client.post(url, params=params, headers=headers, content=content)
    except httpx.HTTPError as exc:
        raise SpeechError(f"{what}: ошибка сети при обращении к SpeechKit ({exc})") from exc
    if resp.status_code != 200:
        raise SpeechError(f"{what}: SpeechKit вернул HTTP {resp.status_code} — {_body_excerpt(resp)}")
    return resp


def _strip_wav_header(audio: bytes) -> bytes:
    """Срезает RIFF/WAV-заголовок, возвращая raw PCM (data-чанк).

    Клиент шлёт WAV (44-байтовый заголовок); STT v1 (format=lpcm) ждёт сырой PCM.
    Если данных мало или сигнатура не RIFF — возвращает вход как есть.
    """
    if len(audio) < 12 or audio[:4] != b"RIFF" or audio[8:12] != b"WAVE":
        return audio
    pos = 12
    end = len(audio)
    while pos + 8 <= end:
        chunk_id = audio[pos:pos + 4]
        (chunk_size,) = struct.unpack_from("<I", audio, pos + 4)
        data_start = pos + 8
        if chunk_id == b"data":
            return audio[data_start:data_start + chunk_size]
        pos = data_start + chunk_size + (chunk_size % 2)  # чанки выровнены по 2 байта
    # data-чанк не найден — пробуем классический 44-байтовый заголовок
    return audio[44:] if len(audio) > 44 else audio


def _parse_stt_json(raw: str) -> str:
    """Разбор ответа STT: v1 {"result": "..."} + v3 chunked (на будущее)."""
    parts: list[str] = []
    for line in raw.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            continue
        result = obj.get("result")
        if isinstance(result, str) and result:
            parts.append(result)
        for chunk in obj.get("chunks", []):
            for alt in chunk.get("alternatives", []):
                if alt.get("text"):
                    parts.append(alt["text"])
        for alt in obj.get("alternatives", []):
            if alt.get("text"):
                parts.append(alt["text"])
    return " ".join(parts).strip()


async def transcribe(audio: bytes, mime: str = "audio/x-wav", *, punctuation: bool = False) -> str:
    """Распознать речь (STT v1, raw LPCM). Возвращает текст."""
    if not settings.speechkit_api_key or not settings.speechkit_folder_id:
        raise SpeechError("SpeechKit не настроен (SPEECHKIT_API_KEY/SPEECHKIT_FOLDER_ID)")
    pcm = _strip_wav_header(audio)
    params: dict[str, object] = {
        "folderId": settings.speechkit_folder_id,
        "lang": "ru-RU",
        "format": "lpcm",
        "sampleRateHertz": STT_SAMPLE_RATE_HZ,
    }
    if punctuation:
        # Пунктуация для диктовки в чате (STT v1 поддерживает параметр).
        params["punctuation"] = "true"
    resp = await _post(
        "STT",
        STT_URL,
        params=params,
        headers=_auth_headers(),
        content=pcm,
    )
    return _parse_stt_json(resp.text)


async def synthesize(text: str, voice: str = "zahar") -> bytes:
    """Синтез речи (TTS v1). Возвращает аудио (mp3)."""
    if not settings.speechkit_api_key or not settings.speechkit_folder_id:
        raise SpeechError("SpeechKit не настроен (SPEECHKIT_API_KEY/SPEECHKIT_FOLDER_ID)")
    resp = await _post(
        "TTS",
        TTS_URL,
        params={
            "text": text[:MAX_TTS_TEXT],
            "voice": voice,
            "format": "mp3",
            "lang": "ru-RU",
            "folderId": settings.speechkit_folder_id,
        },
        headers=_auth_headers(),
    )
    return resp.content
