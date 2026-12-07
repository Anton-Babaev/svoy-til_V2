"""Тест rate-limit на регистрации (защита от brute-force кода регистрации)."""
from app.rate_limit import register_limiter


async def test_register_rate_limited(client):
    register_limiter.reset()
    # 5 попыток с неверным кодом — разрешены (403), 6-я — блокируется (429)
    for _ in range(5):
        resp = await client.post(
            "/api/v1/auth/register",
            json={"name": "x", "registration_code": "wrong-code"},
        )
        assert resp.status_code == 403, resp.text

    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "x", "registration_code": "wrong-code"},
    )
    assert resp.status_code == 429, resp.text
    register_limiter.reset()
