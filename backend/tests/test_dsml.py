"""Тесты разбора DSML-вызовов инструментов DeepSeek (<｜DSML｜ invoke ...>)."""
import json

import pytest

from app.services.agent import (
    _extract_balanced_json,
    _extract_dsml_tool_calls,
    process_command,
)
import app.services.agent as agent_mod


DSML_SAMPLE = (
    '<｜DSML｜ calls>\n'
    '<｜DSML｜ invoke name="create_content_for_approval">\n'
    '<｜DSML｜ parameter name="arguments" string="true">'
    '{"type": "NEWS", "title": "Заголовок", "body": "Текст"}'
    '</｜DSML｜>\n'
    '<｜DSML｜ /invoke>\n'
    '<｜DSML｜ /calls>'
)


def test_extract_dsml_tool_calls():
    calls = _extract_dsml_tool_calls(DSML_SAMPLE)
    assert len(calls) == 1
    fn = calls[0]["function"]
    assert fn["name"] == "create_content_for_approval"
    args = json.loads(fn["arguments"])
    assert args["type"] == "NEWS"
    assert args["title"] == "Заголовок"


def test_extract_balanced_json_nested_strings():
    s = '{"a": "x{y}z", "b": [1, 2], "c": {"d": "}"}} trailing'
    out = _extract_balanced_json(s)
    parsed = json.loads(out)
    assert parsed["a"] == "x{y}z"
    assert parsed["c"]["d"] == "}"


async def test_process_command_handles_dsml(db_session, device_token, monkeypatch, client):
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "dsml-test", "registration_code": "test-registration-code"},
    )
    device_id = resp.json()["device_id"]

    calls = {"n": 0}

    async def fake_chat(messages, **kwargs):
        calls["n"] += 1
        if calls["n"] == 1:
            # Первый ответ — DSML-вызов инструмента (как вернула модель).
            return {"choices": [{"message": {"content": DSML_SAMPLE, "tool_calls": None}}]}
        # Второй ответ — финальный.
        return {"choices": [{"message": {"content": "Готово — отправил на согласование."}}]}

    monkeypatch.setattr(agent_mod.client, "chat_with_retry", fake_chat)

    reply, actions = await process_command(db_session, device_id, "отправь на генерацию")

    assert "отправил" in reply
    assert any(a.get("type") == "navigate_to_approval" for a in actions)
