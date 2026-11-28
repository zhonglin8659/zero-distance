from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response

from app.config import settings
from app.crypto import decrypt_if_needed
from app.deps import get_current_user
from app.models import User

router = APIRouter(tags=["media"])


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

    data = decrypt_if_needed(target.read_bytes())
    return Response(
        content=data,
        media_type="image/jpeg",
        headers={"Cache-Control": "private, max-age=86400"},
    )
