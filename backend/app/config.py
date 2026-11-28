from functools import lru_cache
from pathlib import Path

from pydantic import model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

BASE_DIR = Path(__file__).resolve().parent.parent


class Settings(BaseSettings):
    app_name: str = "ZeroDistance"
    api_prefix: str = "/api/v1"

    # 数据库与各类密钥一律通过环境变量注入，不在代码里保存明文默认值。
    database_url: str = ""
    jwt_secret: str = ""
    jwt_algorithm: str = "HS256"
    access_token_expire_days: int = 30
    admin_token_expire_hours: int = 24
    device_hmac_secret: str = ""

    # 图片及敏感字段应用层加密密钥（Fernet，32 字节 urlsafe-base64）。
    image_encryption_key: str = ""

    admin_username: str = "admin"
    # 全新部署默认管理员账号/密码均为 admin；可用环境变量 ADMIN_PASSWORD 覆盖。
    admin_password: str = "admin"

    default_group_title: str = "默认群聊"
    upload_dir: str = "uploads"
    max_image_mb: int = 10

    model_config = SettingsConfigDict(
        env_file=BASE_DIR / ".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    @model_validator(mode="after")
    def _require_secrets(self) -> "Settings":
        required = {
            "DATABASE_URL": self.database_url,
            "JWT_SECRET": self.jwt_secret,
            "DEVICE_HMAC_SECRET": self.device_hmac_secret,
            "IMAGE_ENCRYPTION_KEY": self.image_encryption_key,
        }
        missing = [name for name, value in required.items() if not value]
        if missing:
            raise ValueError(
                "缺少必要的环境变量（必须通过环境变量/密钥管理提供）: "
                + ", ".join(missing)
            )
        return self

    @property
    def upload_path(self) -> Path:
        path = Path(self.upload_dir)
        return path if path.is_absolute() else BASE_DIR / path


@lru_cache
def get_settings() -> Settings:
    return Settings()


settings = get_settings()
