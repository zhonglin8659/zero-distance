from __future__ import annotations

import io
from datetime import datetime, timezone
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, Depends, File, HTTPException, UploadFile, status
from PIL import Image, UnidentifiedImageError

from app.config import settings
from app.crypto import encrypt_bytes
from app.deps import get_current_user
from app.models import User
from app.schemas import UploadOut


router = APIRouter(prefix="/uploads", tags=["uploads"])
Image.MAX_IMAGE_PIXELS = 40_000_000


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

    try:
        probe = Image.open(io.BytesIO(data))
        probe.verify()
        image = Image.open(io.BytesIO(data))
        image.load()
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError):
        raise HTTPException(status_code=400, detail="不是有效的图片文件") from None

    if image.width < 1 or image.height < 1:
        raise HTTPException(status_code=400, detail="图片尺寸无效")

    if image.mode in ("RGBA", "LA"):
        background = Image.new("RGB", image.size, (255, 255, 255))
        background.paste(image, mask=image.split()[-1])
        image = background
    else:
        image = image.convert("RGB")

    image.thumbnail((1600, 1600), Image.Resampling.LANCZOS)
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", quality=85, optimize=True)
    now = datetime.now(timezone.utc)
    directory = settings.upload_path / "images" / f"{now:%Y}" / f"{now:%m}"
    directory.mkdir(parents=True, exist_ok=True)
    filename = f"{uuid4().hex}.jpg"
    target = directory / filename
    # 落盘前对图片内容做应用层加密（Fernet/AES），磁盘上不是可直接识别的 JPEG。
    target.write_bytes(encrypt_bytes(buffer.getvalue()))

    url = f"/uploads/images/{now:%Y}/{now:%m}/{filename}"
    return UploadOut(url=url, width=image.width, height=image.height)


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