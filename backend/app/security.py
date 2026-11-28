from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
from datetime import datetime, timedelta, timezone

import jwt

from app.config import settings
from app.models import User


PBKDF2_ITERATIONS = 260_000


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, PBKDF2_ITERATIONS)
    return "pbkdf2_sha256${}${}${}".format(
        PBKDF2_ITERATIONS,
        base64.urlsafe_b64encode(salt).decode("ascii"),
        base64.urlsafe_b64encode(digest).decode("ascii"),
    )


def verify_password(password: str, encoded: str | None) -> bool:
    if not encoded:
        return False
    try:
        algorithm, iterations, salt_b64, hash_b64 = encoded.split("$", 3)
        if algorithm != "pbkdf2_sha256":
            return False
        salt = base64.urlsafe_b64decode(salt_b64.encode("ascii"))
        expected = base64.urlsafe_b64decode(hash_b64.encode("ascii"))
        actual = hashlib.pbkdf2_hmac(
            "sha256", password.encode("utf-8"), salt, int(iterations)
        )
        return hmac.compare_digest(actual, expected)
    except (ValueError, TypeError):
        return False


def normalize_device_value(value: str | None) -> str:
    return (value or "").strip().lower()


def compute_device_key(
    android_id: str,
    manufacturer: str = "",
    model: str = "",
    brand: str = "",
    fingerprint: str = "",
) -> str:
    raw = "|".join(
        [
            normalize_device_value(android_id),
            normalize_device_value(manufacturer),
            normalize_device_value(model),
            normalize_device_value(brand),
            normalize_device_value(fingerprint),
        ]
    )
    return hmac.new(
        settings.device_hmac_secret.encode("utf-8"),
        raw.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()


def hash_android_id(android_id: str) -> str:
    return hashlib.sha256(normalize_device_value(android_id).encode("utf-8")).hexdigest()


def generate_nickname(device_key: str) -> str:
    return f"用户{device_key[:6].upper()}"


def create_access_token(user: User, expires_delta: timedelta) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": str(user.id),
        "ver": user.token_version,
        "role": user.role,
        "shadow": bool(user.is_shadow),
        "iat": int(now.timestamp()),
        "exp": int((now + expires_delta).timestamp()),
    }
    return jwt.encode(payload, settings.jwt_secret, algorithm=settings.jwt_algorithm)


def decode_access_token(token: str) -> dict:
    return jwt.decode(token, settings.jwt_secret, algorithms=[settings.jwt_algorithm])


def access_token_seconds(days: int) -> int:
    return days * 24 * 60 * 60