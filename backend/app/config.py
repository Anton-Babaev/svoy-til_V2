from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    app_name: str = "Свой тыл v2"
    env: str = "dev"
    api_v1_prefix: str = "/api/v1"

    database_url: str = "postgresql+asyncpg://svoytil:svoytil@localhost:5432/svoytil"

    deepseek_api_key: str = ""
    deepseek_base_url: str = "https://api.deepseek.com"
    deepseek_model: str = "deepseek-chat"

    site_api_url: str = ""
    site_api_key: str = ""

    registration_code: str = ""

    cors_origins: list[str] = []

    latest_app_version_code: int = 1
    latest_app_version_name: str = "2.0.0"
    apk_sha256: str = ""
    apk_url: str = ""
    release_notes: str = ""

    # Соцсети (токены организации — серверные секреты)
    vk_access_token: str = ""
    vk_group_id: str = ""
    vk_api_version: str = "5.131"

    # Yandex SpeechKit (STT/TTS)
    speechkit_api_key: str = ""
    speechkit_folder_id: str = ""


settings = Settings()
