from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, File, Form, HTTPException, Query, UploadFile, status
from fastapi.responses import Response
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

import structlog

from app.database import get_db
from app.deps import get_current_device
from app.models import Conversation, Device, Message, MessageRole
from app.rate_limit import command_limiter, file_limiter, speech_limiter
from app.schemas import CommandRequest, CommandResponse
from app.services import file_text, speech
from app.services.agent import process_command
from app.services.llm import DeepSeekError

log = structlog.get_logger()

router = APIRouter(prefix="/assistant", tags=["assistant"])


class ConversationOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: str
    started_at: datetime
    ended_at: datetime | None
    summary: str | None


class ConversationPage(BaseModel):
    items: list[ConversationOut]
    next_cursor: str | None = None


class MessageOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: str
    role: str
    content: str
    attachments: list | None
    created_at: datetime


class MessagePage(BaseModel):
    items: list[MessageOut]
    next_cursor: str | None = None


class AudioResponse(BaseModel):
    text: str
    conversation_id: str
    reply: str
    actions: list = Field(default_factory=list)  # B-С4: без mutable default


class TtsRequest(BaseModel):
    text: str
    voice: str = "zahar"


class TranscribeResponse(BaseModel):
    text: str


class ReadFileResponse(BaseModel):
    text: str


# Максимальный размер аудиофайла для STT (B-В4: защита от OOM и злоупотреблений).
MAX_AUDIO_BYTES = 10 * 1024 * 1024  # 10 МБ
MAX_FILE_BYTES = 15 * 1024 * 1024    # 15 МБ для документов
SPEECH_LIMIT = 20                    # вызовов SpeechKit в минуту на устройство


@router.post("/transcribe", response_model=TranscribeResponse)
async def transcribe(
    file: UploadFile = File(...),
    device: Device = Depends(get_current_device),
) -> TranscribeResponse:
    """Только распознавание (без агента) — для диктовки в чате (пунктуация включена)."""
    if not speech_limiter.allow(device.id, limit=SPEECH_LIMIT, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много запросов распознавания. Попробуйте позже"
        )

    audio_bytes = await file.read(MAX_AUDIO_BYTES + 1)
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(
            status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            f"Аудиофайл слишком большой (лимит {MAX_AUDIO_BYTES // (1024 * 1024)} МБ)",
        )
    if not audio_bytes:
        log.warning("stt_empty_file", device_id=device.id)
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Пустой аудиофайл")

    try:
        text = await speech.transcribe(
            audio_bytes, file.content_type or "audio/x-wav", punctuation=True
        )
    except speech.SpeechError as exc:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, str(exc)) from exc
    if not text:
        log.warning(
            "stt_empty_result",
            device_id=device.id,
            audio_bytes=len(audio_bytes),
            content_type=file.content_type,
        )
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Не удалось распознать речь")
    return TranscribeResponse(text=text)


@router.post("/read-file", response_model=ReadFileResponse)
async def read_file(
    file: UploadFile = File(...),
    device: Device = Depends(get_current_device),
) -> ReadFileResponse:
    """Извлечение текста из документа на сервере (для контекста ИИ-помощника).

    Покрывает docx/pdf/xlsx/pptx/odt и обычный текст; возвращает извлечённый текст,
    который клиент подставляет в поле контекста.
    """
    if not file_limiter.allow(device.id, limit=10, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много загрузок. Попробуйте позже"
        )
    data = await file.read(MAX_FILE_BYTES + 1)
    if len(data) > MAX_FILE_BYTES:
        raise HTTPException(
            status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            f"Файл слишком большой (лимит {MAX_FILE_BYTES // (1024 * 1024)} МБ)",
        )
    if not data:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Пустой файл")

    text = file_text.extract_text(file.filename or "", data)
    if not text:
        log.warning("file_text_empty", device_id=device.id, filename=file.filename)
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Не удалось извлечь текст из файла")
    return ReadFileResponse(text=text)


@router.post("/command", response_model=CommandResponse)
async def command(
    req: CommandRequest,
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> CommandResponse:
    """Обработка голосовой/текстовой команды: создать или продолжить диалог, прогнать через агента."""
    if not command_limiter.allow(device.id, limit=30, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много команд. Попробуйте позже"
        )
    if req.conversation_id:
        conversation = await db.scalar(
            select(Conversation).where(
                Conversation.id == req.conversation_id,
                Conversation.device_id == device.id,
            )
        )
        if conversation is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Диалог не найден")
    else:
        conversation = Conversation(device_id=device.id)
        db.add(conversation)
        await db.flush()  # получаем conversation.id

    try:
        reply, actions = await process_command(db, device.id, req.text, conversation.id)
    except DeepSeekError as exc:
        raise HTTPException(
            status.HTTP_502_BAD_GATEWAY, f"Ошибка ИИ-ассистента: {exc.message}"
        ) from exc

    db.add(
        Message(
            conversation_id=conversation.id,
            device_id=device.id,
            role=MessageRole.USER.value,
            content=req.text,
        )
    )
    db.add(
        Message(
            conversation_id=conversation.id,
            device_id=device.id,
            role=MessageRole.ASSISTANT.value,
            content=reply,
            attachments=actions or None,
        )
    )
    await db.commit()

    return CommandResponse(conversation_id=conversation.id, reply=reply, actions=actions)


@router.get("/conversations", response_model=ConversationPage)
async def list_conversations(
    cursor: str | None = Query(None, description="ID последнего элемента предыдущей страницы"),
    limit: int = Query(20, ge=1, le=100),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> ConversationPage:
    """Список диалогов устройства (новые сверху), курсорная пагинация по id (uuid7)."""
    stmt = select(Conversation).where(Conversation.device_id == device.id)
    if cursor:
        stmt = stmt.where(Conversation.id < cursor)
    stmt = stmt.order_by(Conversation.id.desc()).limit(limit + 1)

    rows = list((await db.scalars(stmt)).all())
    has_more = len(rows) > limit
    rows = rows[:limit]
    next_cursor = rows[-1].id if has_more and rows else None
    return ConversationPage(
        items=[ConversationOut.model_validate(r) for r in rows],
        next_cursor=next_cursor,
    )


@router.get("/conversations/{conversation_id}/messages", response_model=MessagePage)
async def list_messages(
    conversation_id: str,
    cursor: str | None = Query(None, description="ID последнего сообщения предыдущей страницы"),
    limit: int = Query(50, ge=1, le=200),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> MessagePage:
    """Сообщения диалога (хронологически), курсорная пагинация по id (uuid7)."""
    conversation = await db.scalar(
        select(Conversation).where(
            Conversation.id == conversation_id,
            Conversation.device_id == device.id,
        )
    )
    if conversation is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Диалог не найден")

    stmt = select(Message).where(
        Message.conversation_id == conversation_id,
        Message.device_id == device.id,
    )
    if cursor:
        stmt = stmt.where(Message.id > cursor)
    stmt = stmt.order_by(Message.id.asc()).limit(limit + 1)

    rows = list((await db.scalars(stmt)).all())
    has_more = len(rows) > limit
    rows = rows[:limit]
    next_cursor = rows[-1].id if has_more and rows else None
    return MessagePage(
        items=[MessageOut.model_validate(r) for r in rows],
        next_cursor=next_cursor,
    )


@router.post("/audio", response_model=AudioResponse)
async def audio(
    file: UploadFile = File(...),
    conversation_id: str | None = Form(default=None),
    device: Device = Depends(get_current_device),
    db: AsyncSession = Depends(get_db),
) -> AudioResponse:
    """Приём аудио (WAV, multipart) → STT (SpeechKit) → агент → текст ответа.

    `conversation_id` — продолжить существующий диалог (иначе создаётся новый).
    """
    # B-В4: SpeechKit — платный API; лимитируем вызовы до проверки файла.
    if not speech_limiter.allow(device.id, limit=SPEECH_LIMIT, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много голосовых команд. Попробуйте позже"
        )

    audio_bytes = await file.read(MAX_AUDIO_BYTES + 1)
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(
            status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            f"Аудиофайл слишком большой (лимит {MAX_AUDIO_BYTES // (1024 * 1024)} МБ)",
        )
    if not audio_bytes:
        log.warning("stt_empty_file", device_id=device.id)
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Пустой аудиофайл")

    try:
        text = await speech.transcribe(audio_bytes, file.content_type or "audio/x-wav")
    except speech.SpeechError as exc:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, str(exc)) from exc
    if not text:
        # Диагностика B-П1: фиксируем размер и тип аудио, чтобы отличать
        # «молчание/короткая запись» от реальной проблемы распознавания.
        log.warning(
            "stt_empty_result",
            device_id=device.id,
            audio_bytes=len(audio_bytes),
            content_type=file.content_type,
        )
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Не удалось распознать речь")

    if conversation_id:
        conversation = await db.scalar(
            select(Conversation).where(
                Conversation.id == conversation_id,
                Conversation.device_id == device.id,
            )
        )
        if conversation is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Диалог не найден")
    else:
        conversation = Conversation(device_id=device.id)
        db.add(conversation)
        await db.flush()

    try:
        reply, actions = await process_command(db, device.id, text, conversation.id)
    except DeepSeekError as exc:
        raise HTTPException(
            status.HTTP_502_BAD_GATEWAY, f"Ошибка ИИ-ассистента: {exc.message}"
        ) from exc

    db.add(Message(conversation_id=conversation.id, device_id=device.id,
                   role=MessageRole.USER.value, content=text))
    db.add(Message(conversation_id=conversation.id, device_id=device.id,
                   role=MessageRole.ASSISTANT.value, content=reply, attachments=actions or None))
    await db.commit()

    return AudioResponse(text=text, conversation_id=conversation.id, reply=reply, actions=actions)


@router.post("/tts")
async def tts(
    req: TtsRequest,
    device: Device = Depends(get_current_device),
) -> Response:
    """Синтез речи (SpeechKit TTS) → аудио mp3."""
    # B-В4: TTS — платный API, тот же лимит, что у STT.
    if not speech_limiter.allow(device.id, limit=SPEECH_LIMIT, window=60):
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много запросов синтеза. Попробуйте позже"
        )
    try:
        audio_bytes = await speech.synthesize(req.text, req.voice)
    except speech.SpeechError as exc:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, str(exc)) from exc
    return Response(content=audio_bytes, media_type="audio/mpeg")
