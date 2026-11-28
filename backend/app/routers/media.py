from __future__ import annotations

import asyncio
from pathlib import Path
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response
from starlette.concurrency import run_in_threadpool

from app.config import settings
from app.crypto import decrypt_if_needed
from app.deps import get_current_user
from app.models import User

router = APIRouter(tags=["media"])

# 解密和读盘是同步 IO/CPU，放到线程池并限制并发，避免阻塞事件循环。
_MEDIA_SEMAPHORE = asyncio.Semaphore(8)


def _read_and_decrypt(path: Path) -> bytes:
    return decrypt_if_needed(path.read_bytes())


@router.get("/uploads/{file_path:path}")
async def get_upload(
    file_path: str,
    _user: Annotated[User, Depends(get_current_user)],
) -> Response:
    """读取上传文件（图片），需登录；文件在磁盘上以加密形式存储，此处解密后返回。"""
    base = settings.upload_path.resolve()
    target = (base / file_path).resolve()
    try:
        target.relative_to(base)
    except ValueError:
        raise HTTPException(status_code=404, detail="文件不存在")
    if not target.is_file():
        raise HTTPException(status_code=404, detail="文件不存在")

    async with _MEDIA_SEMAPHORE:
        data = await run_in_threadpool(_read_and_decrypt, target)
    return Response(
        content=data,
        media_type="image/jpeg",
        headers={"Cache-Control": "private, max-age=86400"},
    )