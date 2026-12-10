"""Тесты приёма диагностических отчётов с устройств."""
import app.routers.diagnostics as diag


async def test_submit_log_without_audio(client, device_headers, monkeypatch, tmp_path):
    monkeypatch.setattr(diag, "DIAG_DIR", tmp_path)
    resp = await client.post(
        "/api/v1/diagnostics",
        headers=device_headers,
        data={"log_text": "line1\nline2"},
    )
    assert resp.status_code == 202, resp.text
    assert resp.json() == {"ok": True, "audio_saved": False}
    logs = list(tmp_path.glob("*.log"))
    assert len(logs) == 1
    assert "line1" in logs[0].read_text(encoding="utf-8")


async def test_submit_log_with_audio(client, device_headers, monkeypatch, tmp_path):
    monkeypatch.setattr(diag, "DIAG_DIR", tmp_path)
    resp = await client.post(
        "/api/v1/diagnostics",
        headers=device_headers,
        data={"log_text": "голос сломался"},
        files={"audio": ("last.wav", b"\x00" * 100, "audio/wav")},
    )
    assert resp.status_code == 202, resp.text
    assert resp.json()["audio_saved"] is True
    assert len(list(tmp_path.glob("*.wav"))) == 1


async def test_submit_requires_auth(client):
    resp = await client.post(
        "/api/v1/diagnostics",
        data={"log_text": "x"},
    )
    assert resp.status_code == 401


async def test_submit_log_too_large_413(client, device_headers, monkeypatch, tmp_path):
    monkeypatch.setattr(diag, "DIAG_DIR", tmp_path)
    monkeypatch.setattr(diag, "MAX_LOG_BYTES", 10)
    resp = await client.post(
        "/api/v1/diagnostics",
        headers=device_headers,
        data={"log_text": "x" * 100},
    )
    assert resp.status_code == 413, resp.text
