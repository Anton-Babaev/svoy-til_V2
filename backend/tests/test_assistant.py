"""Тесты голосового контура: SpeechKit-гвард (503). Без реальной сети — моки speech-вызовов."""
import httpx

import app.services.speech as speech_mod


async def test_tts_unconfigured_returns_503(client, device_headers, monkeypatch):
    async def fake_synthesize(text: str, voice: str = "zahar") -> bytes:
        raise speech_mod.SpeechError("SpeechKit не настроен")

    monkeypatch.setattr(speech_mod, "synthesize", fake_synthesize)
    resp = await client.post(
        "/api/v1/assistant/tts",
        headers=device_headers,
        json={"text": "привет", "voice": "zahar"},
    )
    assert resp.status_code == 503, resp.text


async def test_audio_unconfigured_returns_503(client, device_headers, monkeypatch):
    async def fake_transcribe(audio: bytes, mime: str = "audio/x-wav") -> str:
        raise speech_mod.SpeechError("SpeechKit не настроен")

    monkeypatch.setattr(speech_mod, "transcribe", fake_transcribe)
    resp = await client.post(
        "/api/v1/assistant/audio",
        headers=device_headers,
        files={"file": ("sample.wav", b"\x00\x01\x02\x03\x04", "audio/wav")},
    )
    assert resp.status_code == 503, resp.text


# --- B-П1: HTTP-ошибки SpeechKit должны маппиться в SpeechError (503), а не 500 ---


class _FakeSpeechKitResponse:
    """Поддельный ответ httpx для SpeechKit."""

    def __init__(self, status_code: int, payload):
        self.status_code = status_code
        self._payload = payload
        if isinstance(payload, dict):
            import json

            self.text = json.dumps(payload, ensure_ascii=False)
        else:
            self.text = str(payload)
        self.content = b"fake-audio"

    def json(self):
        return self._payload


class _FakeSpeechKitClient404:
    """httpx.AsyncClient, всегда возвращающий 404 (как Yandex при неверном folderId)."""

    def __init__(self, *args, **kwargs):
        pass

    async def __aenter__(self):
        return self

    async def __aexit__(self, *args):
        return False

    async def post(self, url, **kwargs):
        return _FakeSpeechKitResponse(
            404,
            {"code": 3, "message": "folder not found or access denied"},
        )


class _FakeSpeechKitClientNetworkError:
    """httpx.AsyncClient, кидающий сетевую ошибку."""

    def __init__(self, *args, **kwargs):
        pass

    async def __aenter__(self):
        return self

    async def __aexit__(self, *args):
        return False

    async def post(self, url, **kwargs):
        raise httpx.TransportError("connection refused")


def _configure_speechkit(monkeypatch):
    monkeypatch.setattr(speech_mod.settings, "speechkit_api_key", "test-key")
    monkeypatch.setattr(speech_mod.settings, "speechkit_folder_id", "test-folder")


async def test_audio_speechkit_404_returns_503_not_500(client, device_headers, monkeypatch):
    """Регрессия B-П1: HTTP 404 от Yandex → 503 с текстом, а не 500."""
    _configure_speechkit(monkeypatch)
    monkeypatch.setattr(httpx, "AsyncClient", _FakeSpeechKitClient404)
    resp = await client.post(
        "/api/v1/assistant/audio",
        headers=device_headers,
        files={"file": ("sample.wav", b"\x00\x01\x02\x03\x04", "audio/wav")},
    )
    assert resp.status_code == 503, resp.text
    assert "404" in resp.json()["detail"]


async def test_tts_speechkit_404_returns_503_not_500(client, device_headers, monkeypatch):
    """Регрессия B-П1: HTTP 404 от Yandex TTS → 503 с текстом, а не 500."""
    _configure_speechkit(monkeypatch)
    monkeypatch.setattr(httpx, "AsyncClient", _FakeSpeechKitClient404)
    resp = await client.post(
        "/api/v1/assistant/tts",
        headers=device_headers,
        json={"text": "привет", "voice": "zahar"},
    )
    assert resp.status_code == 503, resp.text
    assert "404" in resp.json()["detail"]


async def test_transcribe_network_error_maps_to_speech_error(monkeypatch):
    _configure_speechkit(monkeypatch)
    monkeypatch.setattr(httpx, "AsyncClient", _FakeSpeechKitClientNetworkError)
    try:
        await speech_mod.transcribe(b"audio-bytes")
    except speech_mod.SpeechError as exc:
        assert "ошибка сети" in str(exc)
    else:
        raise AssertionError("ожидался SpeechError при сетевой ошибке")


# --- B-В4: лимит на платный SpeechKit и лимит размера аудио ---


async def test_audio_speech_rate_limited(client, device_headers, monkeypatch):
    """20 вызовов в минуту на устройство; 21-й — 429 (SpeechKit — платный API)."""
    from app.rate_limit import speech_limiter

    speech_limiter.reset()

    async def fake_transcribe(audio: bytes, mime: str = "audio/x-wav") -> str:
        raise speech_mod.SpeechError("SpeechKit не настроен")

    monkeypatch.setattr(speech_mod, "transcribe", fake_transcribe)
    files = {"file": ("sample.wav", b"\x00\x01\x02\x03\x04", "audio/wav")}
    for _ in range(20):
        resp = await client.post("/api/v1/assistant/audio", headers=device_headers, files=files)
        assert resp.status_code == 503, resp.text  # SpeechError, но вызов засчитан
    resp = await client.post("/api/v1/assistant/audio", headers=device_headers, files=files)
    assert resp.status_code == 429, resp.text
    speech_limiter.reset()


async def test_tts_speech_rate_limited(client, device_headers, monkeypatch):
    from app.rate_limit import speech_limiter

    speech_limiter.reset()

    async def fake_synthesize(text: str, voice: str = "zahar") -> bytes:
        raise speech_mod.SpeechError("SpeechKit не настроен")

    monkeypatch.setattr(speech_mod, "synthesize", fake_synthesize)
    for _ in range(20):
        resp = await client.post(
            "/api/v1/assistant/tts",
            headers=device_headers,
            json={"text": "привет"},
        )
        assert resp.status_code == 503, resp.text
    resp = await client.post(
        "/api/v1/assistant/tts",
        headers=device_headers,
        json={"text": "привет"},
    )
    assert resp.status_code == 429, resp.text
    speech_limiter.reset()


async def test_audio_too_large_rejected_413(client, device_headers, monkeypatch):
    """B-В4: файл больше лимита → 413, не доходя до SpeechKit."""
    import app.routers.assistant as assistant_mod

    monkeypatch.setattr(assistant_mod, "MAX_AUDIO_BYTES", 10)
    files = {"file": ("big.wav", b"\x00" * 11, "audio/wav")}
    resp = await client.post("/api/v1/assistant/audio", headers=device_headers, files=files)
    assert resp.status_code == 413, resp.text


# --- SpeechKit v1 (B-П1): WAV→PCM и разбор v1-ответа ---


def test_strip_wav_header_extracts_data_chunk():
    """Классический 44-байтовый WAV: возвращаются PCM-байты data-чанка."""
    pcm = bytes(range(32))
    header = (
        b"RIFF" + (36 + len(pcm)).to_bytes(4, "little") + b"WAVE"
        + b"fmt " + (16).to_bytes(4, "little") + b"\x01\x00\x01\x00"
        + b"\x80\x3e\x00\x00\x00\x7d\x00\x00\x02\x00\x10\x00"
        + b"data" + len(pcm).to_bytes(4, "little")
    )
    assert speech_mod._strip_wav_header(header + pcm) == pcm


def test_strip_wav_header_non_wav_passthrough():
    """Не-WAV данные возвращаются как есть (не срезаем произвольные байты)."""
    raw = b"\x01\x02\x03\x04\x05"
    assert speech_mod._strip_wav_header(raw) == raw
    assert speech_mod._strip_wav_header(b"") == b""


def test_parse_stt_v1_result():
    """STT v1 отвечает {"result": "..."} — парсер должен вернуть текст."""
    assert speech_mod._parse_stt_json('{"result":"привет"}') == "привет"
    assert speech_mod._parse_stt_json('{"result":""}') == ""
    assert speech_mod._parse_stt_json("not-json") == ""


# --- /assistant/transcribe (диктовка в чате, пунктуация) ---


async def test_transcribe_returns_text(client, device_headers, monkeypatch):
    calls: dict = {}

    async def fake_transcribe(audio: bytes, mime: str = "audio/x-wav", *, punctuation: bool = False) -> str:
        calls["punctuation"] = punctuation
        return "Привет, как дела?"

    monkeypatch.setattr(speech_mod, "transcribe", fake_transcribe)
    resp = await client.post(
        "/api/v1/assistant/transcribe",
        headers=device_headers,
        files={"file": ("s.wav", b"\x00" * 100, "audio/wav")},
    )
    assert resp.status_code == 200, resp.text
    assert resp.json()["text"] == "Привет, как дела?"
    assert calls["punctuation"] is True


async def test_transcribe_empty_result_422(client, device_headers, monkeypatch):
    async def fake_transcribe(audio: bytes, mime: str = "audio/x-wav", *, punctuation: bool = False) -> str:
        return ""

    monkeypatch.setattr(speech_mod, "transcribe", fake_transcribe)
    resp = await client.post(
        "/api/v1/assistant/transcribe",
        headers=device_headers,
        files={"file": ("s.wav", b"\x00" * 100, "audio/wav")},
    )
    assert resp.status_code == 422, resp.text


async def test_transcribe_requires_auth(client):
    resp = await client.post(
        "/api/v1/assistant/transcribe",
        files={"file": ("s.wav", b"\x00" * 100, "audio/wav")},
    )
    assert resp.status_code == 401
