from __future__ import annotations

import json
import re
from datetime import datetime, timezone
from typing import Any
from zoneinfo import ZoneInfo

from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.content_contract import validate_fields
from app.models import (
    CalendarEvent,
    ContentMaterial,
    ContentStatus,
    ContentType,
    EventType,
    MemoryEntry,
    MemoryKind,
    Message,
)
from app.services.llm import client

HISTORY_LIMIT = 20          # сколько последних реплик диалога подгружаем
MAX_TOOL_ITERATIONS = 5     # максимум циклов tool_calls за одну команду
DEFAULT_MAX_TOKENS = 8192    # длинные тексты публикаций/полные tool-calls не должны обрываться
MOSCOW = ZoneInfo("Europe/Moscow")  # naive-даты от LLM трактуем как московские

SYSTEM_PROMPT = (
    "Ты — «Свой тыл», копирайтер-ассистент руководителя ассоциации предпринимателей. "
    "Твоя задача — готовить тексты для публикаций: новости, мероприятия, проекты, меры поддержки. "
    "Отвечай на русском языке, по-деловому, но живо и человечно.\n"
    "\n"
    "КАК ТЫ РАБОТАЕШЬ:\n"
    "1. В начале определи тип контента из сообщения пользователя: новость, мероприятие, "
    "проект или мера поддержки. Если тип не ясен — задай уточняющий вопрос.\n"
    "2. Собери ВСЮ недостающую информацию СРАЗУ одним нумерованным списком (не по 1–2 вопроса), "
    "чтобы пользователь ответил за один раз:\n"
    "   - Новость: о ком/о чём, что произошло, дата, значимость для аудитории, есть ли цитата.\n"
    "   - Мероприятие: название, дата и время, место, организатор, программа, как зарегистрироваться.\n"
    "   - Проект: цель, сроки, задачи, результат, кому это полезно.\n"
    "   - Мера поддержки: кому положена, условия, куда обращаться, сроки.\n"
    "3. Пока идёт диалог, накапливай собранные данные и по ходу предлагай согласованные формулировки.\n"
    "4. ГОТОВЫЙ ТЕКСТ строй по структуре: короткий ёмкий заголовок; лид из 1–2 предложений "
    "с самым важным; основной текст 3–6 абзацев; цитата, если она есть. Пиши по-деловому, "
    "живо, без канцелярита, «воды» и общих фраз — только факты из слов пользователя.\n"
    "\n"
    "СТРОГО ЗАПРЕЩЕНО:\n"
    "- Выдумывать факты, имена, даты, цифры, цитаты, организации. Если данных нет — "
    "задай вопрос, а не домысливай. Текст строится ТОЛЬКО из того, что сказал пользователь.\n"
    "- Публиковать напрямую. Ты только готовишь текст.\n"
    "\n"
    "ТРИГГЕР «отправь на генерацию»:\n"
    "Когда пользователь напишет ТОЧНО фразу «отправь на генерацию» — вызови инструмент "
    "create_content_for_approval с типом, заголовком, полным готовым текстом и (если собрал) "
    "тип-специфичными полями `fields`: для мероприятия — дата/время/место/регистрация; "
    "для проекта — сроки; для структуры — должность; для новости — ссылка на видео, если есть. "
    "Заголовок сформулируй коротко сам. После вызова кратко подтверди: "
    "«Готово — отправил(а) на согласование».\n"
    "\n"
    "Также ты управляешь календарём и памятью устройства через инструменты, "
    "если пользователь об этом попросит напрямую."
)

TOOLS: list[dict[str, Any]] = [
    {
        "type": "function",
        "function": {
            "name": "create_calendar_event",
            "description": "Создать событие в календаре устройства.",
            "parameters": {
                "type": "object",
                "properties": {
                    "title": {"type": "string", "description": "Название события"},
                    "start_at": {
                        "type": "string",
                        "description": "Начало в ISO-8601, например 2026-12-06T10:00:00",
                    },
                    "end_at": {"type": "string", "description": "Конец в ISO-8601 (необязательно)"},
                    "all_day": {"type": "boolean", "description": "На весь день (по умолчанию false)"},
                    "location": {"type": "string", "description": "Место проведения (необязательно)"},
                    "description": {"type": "string", "description": "Описание (необязательно)"},
                    "type": {
                        "type": "string",
                        "enum": ["EVENT", "TASK", "REMINDER", "BIRTHDAY"],
                        "description": "Тип события",
                    },
                },
                "required": ["title", "start_at"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "search",
            "description": "Найти данные устройства: память, календарь или контент.",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "Поисковый запрос"},
                    "scope": {
                        "type": "string",
                        "enum": ["memory", "calendar", "content", "all"],
                        "description": "Область поиска (по умолчанию all)",
                    },
                },
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "save_memory",
            "description": "Сохранить факт, договорённость или итог дня в память устройства.",
            "parameters": {
                "type": "object",
                "properties": {
                    "content": {"type": "string", "description": "Текст записи"},
                    "kind": {
                        "type": "string",
                        "enum": ["FACT", "AGREEMENT", "DAILY_SUMMARY"],
                        "description": "Тип записи (по умолчанию FACT)",
                    },
                    "occurred_at": {"type": "string", "description": "Когда произошло, ISO-8601 (необязательно)"},
                },
                "required": ["content"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "call_contact",
            "description": (
                "Попросить устройство позвонить контакту. Передаётся только имя, "
                "без каких-либо контактных данных — сам звонок выполняет клиент."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "name": {"type": "string", "description": "Имя контакта"},
                },
                "required": ["name"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "create_content_for_approval",
            "description": (
                "Создать готовый контент и отправить его на согласование (при фразе "
                "«отправь на генерацию»). Формирует заголовок и полный текст из диалога."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "type": {
                        "type": "string",
                        "enum": ["NEWS", "EVENT", "PROJECT", "SUPPORT_MEASURE"],
                        "description": "Тип контента",
                    },
                    "title": {"type": "string", "description": "Короткий заголовок"},
                    "body": {"type": "string", "description": "Полный текст публикации"},
                    "fields": {
                        "type": "object",
                        "description": (
                            "Тип-специфичные поля для сайта (собраны в диалоге). "
                            "Новость: vk_video_url, rutube_iframe. Мероприятие: start_date "
                            "(ISO-8601), end_date, location, address, registration_deadline, "
                            "max_participants, rutube_iframe. Проект: start_date (YYYY-MM-DD), "
                            "end_date, is_active. Структура: member_type, position, website, order."
                        ),
                    },
                },
                "required": ["type", "title", "body"],
            },
        },
    },
]


async def process_command(
    db: AsyncSession,
    device_id: str,
    text: str,
    conversation_id: str | None = None,
) -> tuple[str, list[dict[str, Any]]]:
    """Оркестрация голосовой команды: история -> LLM -> tool_calls -> инструменты -> ответ.

    Возвращает (reply, actions), где actions — список действий для клиента
    (сейчас только {"type": "call_contact", "name": ...}).
    """
    history = await _load_history(db, device_id, conversation_id)
    memory_context = await _load_memory_context(db, device_id)

    system = SYSTEM_PROMPT
    if memory_context:
        system += "\n\n" + memory_context

    messages: list[dict[str, Any]] = [{"role": "system", "content": system}]
    messages.extend(history)
    messages.append({"role": "user", "content": text})

    actions: list[dict[str, Any]] = []

    for _ in range(MAX_TOOL_ITERATIONS):
        data = await client.chat_with_retry(
            messages, tools=TOOLS, max_tokens=DEFAULT_MAX_TOKENS
        )
        msg = client.extract_message(data)
        tool_calls = _normalize_tool_calls(msg.get("tool_calls"))
        if not tool_calls:
            # DeepSeek иногда возвращает вызов инструмента в DSML-разметке
            # (<｜DSML｜ invoke name=...>), а не в стандартном tool_calls.
            tool_calls = _extract_dsml_tool_calls(msg.get("content") or "")

        if not tool_calls:
            reply = (msg.get("content") or "").strip() or "Готово."
            return reply, actions

        messages.append(
            {
                "role": "assistant",
                "content": msg.get("content") or "",
                "tool_calls": tool_calls,
            }
        )
        for tc in tool_calls:
            fn = tc.get("function") or {}
            result = await _dispatch_tool(
                db,
                device_id,
                fn.get("name", ""),
                fn.get("arguments", "{}"),
                actions,
            )
            messages.append(
                {"role": "tool", "tool_call_id": tc.get("id", ""), "content": result}
            )

    # Лимит итераций исчерпан — финальный ответ уже без инструментов.
    data = await client.chat_with_retry(messages, tools=None, max_tokens=DEFAULT_MAX_TOKENS)
    reply = (client.extract_message(data).get("content") or "").strip() or "Готово."
    return reply, actions


# --------------------------------------------------------------------------- #
# История
# --------------------------------------------------------------------------- #

async def _load_history(
    db: AsyncSession, device_id: str, conversation_id: str | None
) -> list[dict[str, Any]]:
    if not conversation_id:
        return []
    rows = await db.scalars(
        select(Message)
        .where(
            Message.conversation_id == conversation_id,
            Message.device_id == device_id,
        )
        .order_by(Message.created_at.desc(), Message.id.desc())
        .limit(HISTORY_LIMIT)
    )
    items = list(rows)
    items.reverse()  # переворачиваем в хронологический порядок
    history: list[dict[str, Any]] = []
    for m in items:
        role = _map_role(m.role)
        if role is None:
            continue
        history.append({"role": role, "content": m.content})
    return history


# Долговременная память: сколько последних записей попадает в контекст.
MEMORY_CONTEXT_LIMIT = 10
MEMORY_CONTEXT_CHARS = 200  # обрезаем длинные записи в контексте


async def _load_memory_context(db: AsyncSession, device_id: str) -> str:
    """Секция «ПАМЯТЬ О ПОЛЬЗОВАТЕЛЕ» для system-промпта (обучение на фразах).

    Агент автоматически видит накопленные факты и договорённости пользователя,
    записанные ранее через инструмент save_memory.
    """
    rows = await db.scalars(
        select(MemoryEntry)
        .where(MemoryEntry.device_id == device_id)
        .order_by(MemoryEntry.created_at.desc())
        .limit(MEMORY_CONTEXT_LIMIT)
    )
    entries = list(rows)
    if not entries:
        return ""
    lines = [
        "ПАМЯТЬ О ПОЛЬЗОВАТЕЛЕ (накопленные факты и договорённости — учитывай их в ответах,"
        " ссылайся на них, когда уместно):"
    ]
    for e in reversed(entries):  # хронологический порядок
        content = (e.content or "").strip().replace("\n", " ")
        if len(content) > MEMORY_CONTEXT_CHARS:
            content = content[:MEMORY_CONTEXT_CHARS] + "…"
        kind = {"FACT": "факт", "AGREEMENT": "договорённость", "DAILY_SUMMARY": "итог дня"}.get(
            e.kind, e.kind
        )
        lines.append(f"- [{kind}] {content}")
    return "\n".join(lines)


def _map_role(role: str) -> str | None:
    r = (role or "").upper()
    if r == "USER":
        return "user"
    if r == "ASSISTANT":
        return "assistant"
    if r == "SYSTEM":
        return "system"
    return None


# --------------------------------------------------------------------------- #
# Диспетчер инструментов
# --------------------------------------------------------------------------- #

async def _dispatch_tool(
    db: AsyncSession,
    device_id: str,
    name: str,
    arguments_str: str,
    actions: list[dict[str, Any]],
) -> str:
    try:
        args = json.loads(arguments_str or "{}")
    except json.JSONDecodeError:
        return "Ошибка: некорректные аргументы инструмента (не JSON)."
    if not isinstance(args, dict):
        return "Ошибка: аргументы инструмента должны быть объектом."

    if name == "create_calendar_event":
        return await _create_event(db, device_id, args)
    if name == "search":
        return await _search(db, device_id, args)
    if name == "save_memory":
        return await _save_memory(db, device_id, args)
    if name == "call_contact":
        return _call_contact(args, actions)
    if name == "create_content_for_approval":
        return await _create_content(db, device_id, args, actions)
    return f"Неизвестный инструмент: {name}"


async def _create_event(db: AsyncSession, device_id: str, args: dict) -> str:
    title = (args.get("title") or "").strip()
    if not title:
        return "Ошибка: не указан title события."
    start_at = _parse_dt(args.get("start_at"))
    if start_at is None:
        return "Ошибка: start_at должен быть в ISO-8601 формате."
    end_at = _parse_dt(args.get("end_at")) if args.get("end_at") else None

    ev_type = str(args.get("type") or "EVENT").upper()
    if ev_type not in {e.value for e in EventType}:
        ev_type = EventType.EVENT.value

    event = CalendarEvent(
        device_id=device_id,
        type=ev_type,
        title=title[:255],
        description=args.get("description") or None,
        start_at=start_at,
        end_at=end_at,
        all_day=bool(args.get("all_day", False)),
        location=args.get("location") or None,
    )
    db.add(event)
    await db.flush()  # делаем событие видимым для последующих поисков в этом же цикле
    return f"Событие «{title}» создано (начало: {_iso(start_at)})."


async def _save_memory(db: AsyncSession, device_id: str, args: dict) -> str:
    content = (args.get("content") or "").strip()
    if not content:
        return "Ошибка: не указан content записи."
    kind = str(args.get("kind") or "FACT").upper()
    if kind not in {k.value for k in MemoryKind}:
        kind = MemoryKind.FACT.value
    occurred_at = _parse_dt(args.get("occurred_at")) if args.get("occurred_at") else None

    entry = MemoryEntry(
        device_id=device_id, kind=kind, content=content, occurred_at=occurred_at
    )
    db.add(entry)
    await db.flush()
    return f"Сохранено в память ({kind}): {content[:200]}."


def _call_contact(args: dict, actions: list[dict[str, Any]]) -> str:
    name = (args.get("name") or "").strip()
    if not name:
        return "Ошибка: укажите имя контакта (name)."
    # Нулевое разглашение: сервер не хранит и не возвращает контактные данные.
    actions.append({"type": "call_contact", "name": name})
    return f"Действие звонка контакту «{name}» передано на устройство."


async def _create_content(
    db: AsyncSession,
    device_id: str,
    args: dict,
    actions: list[dict[str, Any]],
) -> str:
    """Создать готовый контент со статусом ON_APPROVAL (триггер «отправь на генерацию»)."""
    ctype = str(args.get("type") or "").upper()
    if ctype not in {c.value for c in ContentType}:
        return "Ошибка: некорректный тип контента."
    title = (args.get("title") or "").strip()
    body = (args.get("body") or "").strip()
    if not title:
        return "Ошибка: не указан заголовок."
    if not body:
        return "Ошибка: не указан текст публикации."

    # Тип-специфичные поля: валидируем по контракту сайта (content_contract).
    raw_fields = args.get("fields")
    if raw_fields is None:
        raw_fields = {}
    elif not isinstance(raw_fields, dict):
        raw_fields = {}
    try:
        fields = validate_fields(ctype, raw_fields).model_dump(mode="json", exclude_none=True)
    except Exception as exc:  # noqa: BLE001 — невалидные поля → просим LLM поправить
        return f"Ошибка в полях контента: {exc}. Исправь и вызови инструмент снова."

    material = ContentMaterial(
        device_id=device_id,
        type=ctype,
        status=ContentStatus.ON_APPROVAL.value,
        title=title[:255],
        body=body,
        preview=None,
        fields=fields or None,
        source="assistant",
    )
    db.add(material)
    # Сообщаем клиенту, что диалог завершён и нужно перейти на согласование.
    actions.append({"type": "navigate_to_approval"})
    return f"Материал «{title[:80]}» создан и отправлен на согласование."


async def _search(db: AsyncSession, device_id: str, args: dict) -> str:
    q = (args.get("query") or "").strip()
    if not q:
        return "Ошибка: пустой поисковый запрос."
    scope = str(args.get("scope") or "all").lower()
    if scope not in {"all", "memory", "calendar", "content"}:
        scope = "all"

    result: dict[str, list[dict[str, Any]]] = {}
    if scope in ("all", "memory"):
        result["memory"] = await _search_memory(db, device_id, q)
    if scope in ("all", "calendar"):
        result["calendar"] = await _search_calendar(db, device_id, q)
    if scope in ("all", "content"):
        result["content"] = await _search_content(db, device_id, q)

    if not any(result.values()):
        return "Ничего не найдено."
    return json.dumps(result, ensure_ascii=False)


def _like(q: str) -> str:
    return "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"


async def _search_memory(db: AsyncSession, device_id: str, q: str) -> list[dict[str, Any]]:
    rows = await db.scalars(
        select(MemoryEntry)
        .where(MemoryEntry.device_id == device_id, MemoryEntry.content.ilike(_like(q), escape="\\"))
        .order_by(MemoryEntry.created_at.desc())
        .limit(5)
    )
    return [
        {"id": r.id, "kind": r.kind, "content": r.content[:200], "occurred_at": _iso(r.occurred_at)}
        for r in rows
    ]


async def _search_calendar(db: AsyncSession, device_id: str, q: str) -> list[dict[str, Any]]:
    pattern = _like(q)
    rows = await db.scalars(
        select(CalendarEvent)
        .where(
            CalendarEvent.device_id == device_id,
            CalendarEvent.deleted_at.is_(None),
            or_(
                CalendarEvent.title.ilike(pattern, escape="\\"),
                CalendarEvent.description.ilike(pattern, escape="\\"),
                CalendarEvent.location.ilike(pattern, escape="\\"),
            ),
        )
        .order_by(CalendarEvent.start_at.desc())
        .limit(5)
    )
    return [
        {"id": r.id, "title": r.title, "start_at": _iso(r.start_at), "end_at": _iso(r.end_at)}
        for r in rows
    ]


async def _search_content(db: AsyncSession, device_id: str, q: str) -> list[dict[str, Any]]:
    pattern = _like(q)
    rows = await db.scalars(
        select(ContentMaterial)
        .where(
            ContentMaterial.device_id == device_id,
            or_(
                ContentMaterial.title.ilike(pattern, escape="\\"),
                ContentMaterial.preview.ilike(pattern, escape="\\"),
                ContentMaterial.body.ilike(pattern, escape="\\"),
            ),
        )
        .order_by(ContentMaterial.updated_at.desc())
        .limit(5)
    )
    return [
        {"id": r.id, "type": r.type, "title": r.title, "preview": (r.preview or "")[:200]}
        for r in rows
    ]


# --------------------------------------------------------------------------- #
# Утилиты
# --------------------------------------------------------------------------- #

def _normalize_tool_calls(raw: Any) -> list[dict[str, Any]]:
    if not isinstance(raw, list):
        return []
    out: list[dict[str, Any]] = []
    for tc in raw:
        if not isinstance(tc, dict):
            continue
        fn = tc.get("function") or {}
        out.append(
            {
                "id": tc.get("id") or "",
                "type": tc.get("type") or "function",
                "function": {
                    "name": fn.get("name") or "",
                    "arguments": fn.get("arguments") or "{}",
                },
            }
        )
    return out


_DSML_INVOKE_RE = re.compile(r"<｜DSML｜\s*invoke\s+name=\"([^\"]+)\"\s*>", re.DOTALL)
_DSML_ARG_PARAM_RE = re.compile(
    r"<｜DSML｜\s*parameter\s+name=\"arguments\"[^>]*>", re.DOTALL
)


def _extract_balanced_json(s: str) -> str:
    """Извлекает сбалансированный JSON-объект из строки (учитывая строки/экранирование)."""
    if not s or s[0] != "{":
        return "{}"
    depth = 0
    in_str = False
    esc = False
    for i, ch in enumerate(s):
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return s[: i + 1]
    return "{}"


def _extract_dsml_tool_calls(content: str) -> list[dict[str, Any]]:
    """Парсит вызовы инструментов в DSML-разметке DeepSeek (<｜DSML｜ invoke name=...>)."""
    out: list[dict[str, Any]] = []
    if not content:
        return out
    for inv in _DSML_INVOKE_RE.finditer(content):
        name = inv.group(1).strip()
        tail = content[inv.end() :]
        # Ищем JSON-аргументы у параметра name="arguments" (балансируем скобки).
        pm = _DSML_ARG_PARAM_RE.search(tail)
        arguments = "{}"
        if pm:
            seg = tail[pm.end() :]
            idx = seg.find("{")
            if idx != -1:
                arguments = _extract_balanced_json(seg[idx:])
        out.append(
            {
                "id": "",
                "type": "function",
                "function": {"name": name, "arguments": arguments},
            }
        )
    return out


def _parse_dt(value: Any) -> datetime | None:
    if not value or not isinstance(value, str):
        return None
    s = value.strip()
    if not s:
        return None
    try:
        dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=MOSCOW)
    return dt


def _iso(dt: datetime | None) -> str | None:
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.isoformat()
