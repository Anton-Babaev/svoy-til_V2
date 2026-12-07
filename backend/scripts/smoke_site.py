"""Smoke-проверка доступности сайта организации (read-only GET)."""
from __future__ import annotations

import asyncio
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import httpx  # noqa: E402

from app.config import settings  # noqa: E402


async def main() -> None:
    url = f"{settings.site_api_url.rstrip('/')}/api/events/list/"
    print("site_api_url:", settings.site_api_url)
    try:
        async with httpx.AsyncClient(timeout=12.0) as client:
            resp = await client.get(url)
            print("status:", resp.status_code)
            print("content-type:", resp.headers.get("content-type"))
            print("body:", resp.text[:300].replace("\n", " "))
    except Exception as exc:  # noqa: BLE001
        print("error:", type(exc).__name__, str(exc)[:200])


asyncio.run(main())
