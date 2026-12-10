from __future__ import annotations

import logging
import uuid
from contextlib import asynccontextmanager

import structlog
from fastapi import FastAPI, HTTPException, Request, status
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from prometheus_fastapi_instrumentator import Instrumentator

from app.config import settings
from app.routers import (
    assistant,
    auth,
    calendar,
    contacts,
    content,
    diagnostics,
    documents,
    features,
    health,
    memory,
    search,
    secrets,
    settings_router,
    sync,
    updates,
)

logging.basicConfig(level=logging.INFO)
structlog.configure(
    processors=[
        structlog.contextvars.merge_contextvars,
        structlog.processors.add_log_level,
        structlog.processors.TimeStamper(fmt="iso"),
        structlog.processors.JSONRenderer(),
    ]
)
log = structlog.get_logger()

@asynccontextmanager
async def lifespan(_: FastAPI):
    yield
    # При остановке закрываем HTTP-клиенты (иначе висящие соединения).
    from app.services.llm import client as llm_client

    await llm_client.aclose()


app = FastAPI(
    title=settings.app_name,
    version="2.0.0",
    openapi_url=f"{settings.api_v1_prefix}/openapi.json",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.cors_origins or ["*"],
    allow_credentials=not bool(settings.cors_origins),
    allow_methods=["*"],
    allow_headers=["*"],
)

Instrumentator().instrument(app).expose(app, endpoint="/metrics", include_in_schema=False)


def _problem(status_code: int, title: str, detail: str, trace_id: str) -> JSONResponse:
    return JSONResponse(
        status_code=status_code,
        content={"type": "about:blank", "title": title, "status": status_code,
                 "detail": detail, "traceId": trace_id},
    )


@app.exception_handler(RequestValidationError)
async def validation_handler(request: Request, exc: RequestValidationError):
    return _problem(422, "Validation error", str(exc.errors())[:500], _trace(request))


@app.exception_handler(HTTPException)
async def http_handler(request: Request, exc: HTTPException):
    return _problem(exc.status_code, exc.detail or "Error", exc.detail or "Error", _trace(request))


@app.exception_handler(Exception)
async def unhandled_handler(request: Request, exc: Exception):
    log.exception("unhandled_error", path=request.url.path, error=str(exc))
    return _problem(500, "Internal error", "Внутренняя ошибка сервера", _trace(request))


def _trace(request: Request) -> str:
    return request.headers.get("x-request-id") or uuid.uuid4().hex[:16]


for r in (health, auth, content, calendar, contacts, secrets, documents,
          assistant, memory, search, sync, updates, settings_router, features,
          diagnostics):
    app.include_router(r.router, prefix=settings.api_v1_prefix)
