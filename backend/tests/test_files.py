"""Тесты извлечения текста из документов (серверная сторона)."""
import io

from app.services import file_text


def test_plain_text():
    assert file_text.extract_text("note.txt", "Привет, мир".encode("utf-8")) == "Привет, мир"


def test_docx_roundtrip():
    from docx import Document

    doc = Document()
    doc.add_paragraph("Первая строка контекста")
    doc.add_paragraph("Вторая строка")
    buf = io.BytesIO()
    doc.save(buf)
    text = file_text.extract_text("doc.docx", buf.getvalue())
    assert "Первая строка контекста" in text
    assert "Вторая строка" in text


def test_xlsx_roundtrip():
    from openpyxl import Workbook

    wb = Workbook()
    ws = wb.active
    ws.append(["Название", "Значение"])
    ws.append(["Доход", 12345])
    buf = io.BytesIO()
    wb.save(buf)
    text = file_text.extract_text("data.xlsx", buf.getvalue())
    assert "Доход" in text
    assert "12345" in text


def test_unsupported_returns_none():
    assert file_text.extract_text("file.bin", b"\x00\x01\x02\xff\xfe") is None
