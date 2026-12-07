"""Экспорт OpenAPI-контракта в backend/openapi.json (OpenAPI-first)."""
from __future__ import annotations

import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
os.environ.setdefault("DATABASE_URL", "sqlite+aiosqlite:///:memory:")

from app.main import app  # noqa: E402

spec = app.openapi()
out = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "openapi.json")
with open(out, "w", encoding="utf-8") as f:
    json.dump(spec, f, ensure_ascii=False, indent=2)
print("saved", out, "| paths:", len(spec.get("paths", {})))
