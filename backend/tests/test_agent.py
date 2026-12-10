"""Тесты агента: долговременная память попадает в контекст LLM (обучение на фразах)."""
import app.services.agent as agent_mod
from app.models import MemoryEntry, MemoryKind


async def _seed_memory(db, device_id: str):
    db.add(
        MemoryEntry(
            device_id=device_id,
            kind=MemoryKind.FACT.value,
            content="Пользователя зовут Антон, он руководит ассоциацией предпринимателей",
        )
    )
    db.add(
        MemoryEntry(
            device_id=device_id,
            kind=MemoryKind.AGREEMENT.value,
            content="Договорились: отчёты присылать по пятницам до 18:00",
        )
    )
    await db.commit()


async def test_memory_context_injected_into_system_prompt(db_session, device_token, monkeypatch, client):
    # регистрируем устройство через API (для получения device_id)
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "agent-memory-test", "registration_code": "test-registration-code"},
    )
    device_id = resp.json()["device_id"]
    await _seed_memory(db_session, device_id)

    captured: dict = {}

    async def fake_chat(messages, **kwargs):
        captured["system"] = messages[0]["content"]
        return {"choices": [{"message": {"content": "Понял, Антон."}}]}

    monkeypatch.setattr(agent_mod.client, "chat_with_retry", fake_chat)

    reply, actions = await agent_mod.process_command(db_session, device_id, "привет")

    assert reply == "Понял, Антон."
    system = captured["system"]
    assert "ПАМЯТЬ О ПОЛЬЗОВАТЕЛЕ" in system
    assert "Антон" in system
    assert "пятницам" in system


async def test_memory_context_empty_without_entries(db_session, device_token, monkeypatch, client):
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "agent-empty-test", "registration_code": "test-registration-code"},
    )
    device_id = resp.json()["device_id"]

    captured: dict = {}

    async def fake_chat(messages, **kwargs):
        captured["system"] = messages[0]["content"]
        return {"choices": [{"message": {"content": "Ок"}}]}

    monkeypatch.setattr(agent_mod.client, "chat_with_retry", fake_chat)
    await agent_mod.process_command(db_session, device_id, "привет")
    assert "ПАМЯТЬ О ПОЛЬЗОВАТЕЛЕ" not in captured["system"]
