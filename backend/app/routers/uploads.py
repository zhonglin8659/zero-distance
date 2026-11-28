from __future__ import annotations

import asyncio
import io
from datetime import datetime, timezone
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status
from PIL import Image, UnidentifiedImageError
from starlette.concurrency import run_in_threadpool

from app.config import settings
from app.crypto import encrypt_bytes
from app.deps import get_current_user
from app.models import User
from app.schemas import UploadOut


router = APIRouter(prefix="/uploads", tags=["uploads"])
Image.MAX_IMAGE_PIXELS = 40_000_000

# 图片解码/缩放/加密是 CPU + 磁盘操作，限制并发避免瞬间打满内存和事件循环。
_IMAGE_SEMAPHORE = asyncio.Semaphore(4)


def _process_image(data: bytes) -> UploadOut:
    """同步处理图片：校验、缩放、生成缩略图、加密落盘。由线程池调用。"""
    try:
        with Image.open(io.BytesIO(data)) as probe:
            probe.verify()
        with Image.open(io.BytesIO(data)) as image:
            image.load()
            if image.width < 1 or image.height < 1:
                raise HTTPException(status_code=400, detail="图片尺寸无效")

            if image.mode in ("RGBA", "LA"):
                background = Image.new("RGB", image.size, (255, 255, 255))
                background.paste(image, mask=image.split()[-1])
                image = background
            else:
                image = image.convert("RGB")

            image.thumbnail((1600, 1600), Image.Resampling.LANCZOS)
            width, height = image.size

            full_buffer = io.BytesIO()
            image.save(full_buffer, format="JPEG", quality=85, optimize=True)

            thumb = image.copy()
            thumb.thumbnail((480, 480), Image.Resampling.LANCZOS)
            thumb_buffer = io.BytesIO()
            thumb.save(thumb_buffer, format="JPEG", quality=80, optimize=True)
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError):
        raise HTTPException(status_code=400, detail="不是有效的图片文件") from None

    now = datetime.now(timezone.utc)
    directory = settings.upload_path / "images" / f"{now:%Y}" / f"{now:%m}"
    directory.mkdir(parents=True, exist_ok=True)
    stem = uuid4().hex
    full_name = f"{stem}.jpg"
    thumb_name = f"{stem}_thumb.jpg"
    # 落盘前对图片内容做应用层加密（Fernet/AES），磁盘上不是可直接识别的 JPEG。
    (directory / full_name).write_bytes(encrypt_bytes(full_buffer.getvalue()))
    (directory / thumb_name).write_bytes(encrypt_bytes(thumb_buffer.getvalue()))

    prefix = f"/uploads/images/{now:%Y}/{now:%m}"
    return UploadOut(
        url=f"{prefix}/{full_name}",
        thumb_url=f"{prefix}/{thumb_name}",
        width=width,
        height=height,
    )


async def _store_image(file: UploadFile) -> UploadOut:
    max_bytes = settings.max_image_mb * 1024 * 1024
    data = await file.read(max_bytes + 1)
    await file.close()
    if len(data) > max_bytes:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail=f"图片不能超过 {settings.max_image_mb}MB",
        )
    if not data:
        raise HTTPException(status_code=400, detail="图片为空")

    async with _IMAGE_SEMAPHORE:
        return await run_in_threadpool(_process_image, data)


@router.post("/image", response_model=UploadOut)
async def upload_image(
    user: Annotated[User, Depends(get_current_user)],
    file: UploadFile = File(...),
) -> UploadOut:
    return await _store_image(file)


@router.post("/register-image", response_model=UploadOut)
async def upload_register_image(
    file: UploadFile = File(...),
) -> UploadOut:
    """注册时上传身份证照片，无需登录。"""
    return await _store_image(file)