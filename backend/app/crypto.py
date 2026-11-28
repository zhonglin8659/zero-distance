from __future__ import annotations

import base64
import hashlib
from functools import lru_cache
from pathlib import Path

from cryptography.fernet import Fernet, InvalidToken

from app.config import settings

_ENC_PREFIX = "enc:v1:"


@lru_cache
def _fernet() -> Fernet:
    raw = (settings.image_encryption_key or "").strip()
    try:
        return Fernet(raw.encode("ascii"))
    except Exception:
        # 容忍任意长度/格式的密钥：用 SHA-256 派生一个合法的 Fernet key。
        digest = hashlib.sha256(raw.encode("utf-8")).digest()
        return Fernet(base64.urlsafe_b64encode(digest))


def encrypt_bytes(data: bytes) -> bytes:
    return _fernet().encrypt(data)


def decrypt_bytes(token: bytes) -> bytes:
    return _fernet().decrypt(token)


def decrypt_if_needed(data: bytes) -> bytes:
    """解密密文；若为历史明文文件则原样返回（兼容用）。"""
    try:
        return decrypt_bytes(data)
    except InvalidToken:
        return data


def encrypt_file(path: Path, data: bytes) -> None:
    path.write_bytes(encrypt_bytes(data))


def encrypt_text(value: str | None) -> str | None:
    if value is None or value == "":
        return value
    if value.startswith(_ENC_PREFIX):
        return value
    token = encrypt_bytes(value.encode("utf-8")).decode("ascii")
    return _ENC_PREFIX + token


def decrypt_text(value: str | None) -> str | None:
    if value is None or value == "":
        return value
    if not value.startswith(_ENC_PREFIX):
        return value
    token = value[len(_ENC_PREFIX):].encode("ascii")
    return decrypt_bytes(token).decode("utf-8")
