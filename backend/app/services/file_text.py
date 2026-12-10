"""Извлечение текста из документов (для контекста ИИ-помощника).

Серверная сторона: Python-библиотеки покрывают почти все популярные форматы —
docx, pdf, xlsx, pptx, odt и обычный текст (txt/md/csv/json/html/rtf).
Возвращает None, если извлечь текст не удалось.
"""
from __future__ import annotations

import io
import re
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET

MAX_TEXT_CHARS = 20000
_TAG_RE = re.compile(r"<[^>]+>")


def extract_text(filename: str, data: bytes) -> str | None:
    ext = Path(filename or "").suffix.lower()

    handlers = {
        ".docx": _docx,
        ".pdf": _pdf,
        ".xlsx": _xlsx,
        ".xlsm": _xlsx,
        ".pptx": _pptx,
        ".odt": _odt,
    }
    handler = handlers.get(ext, _plain)
    try:
        text = handler(data)
    except Exception:  # noqa: BLE001 — любой сбой формата = «не распознали»
        return None
    if not text:
        return None
    text = re.sub(r"[ \t]+", " ", text).strip()
    return text[:MAX_TEXT_CHARS] if text else None


def _plain(data: bytes) -> str:
    if b"\x00" in data:  # бинарный файл без распознанного формата
        return ""
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        return data.decode("windows-1251", errors="replace")


def _docx(data: bytes) -> str:
    from docx import Document  # noqa: PLC0415

    doc = Document(io.BytesIO(data))
    return "\n".join(p.text for p in doc.paragraphs)


def _pdf(data: bytes) -> str:
    from pypdf import PdfReader  # noqa: PLC0415

    reader = PdfReader(io.BytesIO(data))
    return "\n".join((page.extract_text() or "") for page in reader.pages)


def _xlsx(data: bytes) -> str:
    from openpyxl import load_workbook  # noqa: PLC0415

    wb = load_workbook(io.BytesIO(data), read_only=True, data_only=True)
    rows: list[str] = []
    for ws in wb.worksheets:
        for row in ws.iter_rows(values_only=True):
            cells = [str(c) for c in row if c is not None]
            if cells:
                rows.append(" ".join(cells))
    return "\n".join(rows)


def _pptx(data: bytes) -> str:
    from pptx import Presentation  # noqa: PLC0415

    prs = Presentation(io.BytesIO(data))
    parts: list[str] = []
    for slide in prs.slides:
        for shape in slide.shapes:
            if hasattr(shape, "text") and shape.text:
                parts.append(shape.text)
    return "\n".join(parts)


def _odt(data: bytes) -> str:
    xml = _zip_entry(data, "content.xml")
    if xml is None:
        return ""
    # Текст в абзацах <text:p> / заголовках <text:h>.
    root = ET.fromstring(xml.encode("utf-8"))
    ns = {"text": "urn:oasis:names:tc:opendocument:xmlns:text:1.0"}
    parts = [el.text or "" for el in root.iter() if el.tag.split("}")[-1] in ("p", "h")]
    return "\n".join(p for p in parts if p.strip())


def _zip_entry(data: bytes, name: str) -> str | None:
    with zipfile.ZipFile(io.BytesIO(data)) as zf:
        for info in zf.infolist():
            if info.filename.lower() == name.lower():
                return zf.read(info).decode("utf-8", errors="replace")
    return None
