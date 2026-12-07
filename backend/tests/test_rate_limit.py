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


async def test_register_rate_limit_uses_last_hop_of_xff(client):
    """B-В3: nginx добавляет реальный IP в КОНЕЦ X-Forwarded-For — лимитер
    должен считать по последнему элементу, а подделка первого не сбрасывает счётчик."""
    register_limiter.reset()
    # 5 попыток с подделанными разными первыми элементами, но одним реальным IP в конце
    for i in range(5):
        resp = await client.post(
            "/api/v1/auth/register",
            json={"name": "x", "registration_code": "wrong-code"},
            headers={"X-Forwarded-For": f"10.0.0.{i}, 203.0.113.7"},
        )
        assert resp.status_code == 403, resp.text

    # 6-я: другой подделанный первый элемент, тот же реальный IP → всё ещё 429
    resp = await client.post(
        "/api/v1/auth/register",
        json={"name": "x", "registration_code": "wrong-code"},
        headers={"X-Forwarded-For": "192.168.1.99, 203.0.113.7"},
    )
    assert resp.status_code == 429, resp.text
    register_limiter.reset()
