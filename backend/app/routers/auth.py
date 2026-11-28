from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.crypto import encrypt_text
from app.database import get_db
from app.models import Device, User
from app.schemas import (
    AdminLoginRequest,
    AdminTokenResponse,
    DeviceAuthRequest,
    LoginRequest,
    RegisterRequest,
    RegisterResponse,
    TokenResponse,
)
from app.security import (
    access_token_seconds,
    compute_device_key,
    create_access_token,
    generate_nickname,
    hash_android_id,
    hash_password,
    verify_password,
)
from app.serializers import public_user_out
from app.services import create_message, ensure_default_membership, is_service_terminated


router = APIRouter(prefix="/auth", tags=["auth"])


async def _upsert_device(
    db: AsyncSession,
    user: User,
    device_key: str,
    device_info,
) -> None:
    result = await db.execute(select(Device).where(Device.device_key == device_key))
    row = result.scalar_one_or_none()
    now = datetime.now(timezone.utc)
    if row is None:
        db.add(
            Device(
                user_id=user.id,
                device_key=device_key,
                android_id_hash=hash_android_id(device_info.android_id),
                manufacturer=device_info.manufacturer or None,
                model=device_info.model or None,
                brand=device_info.brand or None,
                fingerprint=device_info.fingerprint or None,
                app_version=device_info.app_version or None,
                last_seen_at=now,
            )
        )
    else:
        row.user_id = user.id
        row.android_id_hash = hash_android_id(device_info.android_id)
        row.manufacturer = device_info.manufacturer or None
        row.model = device_info.model or None
        row.brand = device_info.brand or None
        row.fingerprint = device_info.fingerprint or None
        row.app_version = device_info.app_version or None
        row.last_seen_at = now


def _device_key_from(info) -> str:
    return compute_device_key(
        android_id=info.android_id,
        manufacturer=info.manufacturer,
        model=info.model,
        brand=info.brand,
        fingerprint=info.fingerprint,
    )


@router.post("/device", response_model=TokenResponse)
async def device_auth(
    payload: DeviceAuthRequest,
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TokenResponse:
    if await is_service_terminated(db):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台服务已终止，暂时无法使用",
        )
    info = payload.device
    device_key = _device_key_from(info)
    result = await db.execute(select(User).where(User.device_key == device_key))
    user = result.scalar_one_or_none()
    now = datetime.now(timezone.utc)
    default_group_id: int | None = None

    if user is None:
        user = User(
            device_key=device_key,
            nickname=generate_nickname(device_key),
            role="normal",
            status="active",
            is_shadow=False,
            token_version=0,
            last_seen_at=now,
        )
        db.add(user)
        await db.flush()

        await _upsert_device(db, user, device_key, info)
        group = await ensure_default_membership(db, user)
        if group is not None:
            default_group_id = group.id
            await create_message(
                db,
                group,
                None,
                "system",
                content=f"{user.nickname} 加入了群聊",
                public_id="system",
                sender_name="系统",
            )
        await db.commit()
        await db.refresh(user)
    else:
        if user.status != "active":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="账号已被封禁，请联系平台管理员",
            )
        if user.role == "super_admin":
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="管理员请使用管理入口登录",
            )

        user.last_seen_at = now
        await _upsert_device(db, user, device_key, info)
        group = await ensure_default_membership(db, user)
        if group is not None:
            default_group_id = group.id
        await db.commit()
        await db.refresh(user)

    token = create_access_token(
        user, timedelta(days=settings.access_token_expire_days)
    )
    return TokenResponse(
        access_token=token,
        expires_in=access_token_seconds(settings.access_token_expire_days),
        user=public_user_out(user),
        default_group_id=default_group_id,
    )


@router.post("/admin/login", response_model=AdminTokenResponse)
async def admin_login(
    payload: AdminLoginRequest,
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminTokenResponse:
    result = await db.execute(select(User).where(User.username == payload.username))
    user = result.scalar_one_or_none()
    if (
        user is None
        or user.role != "super_admin"
        or not user.is_shadow
        or not verify_password(payload.password, user.password_hash)
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="管理员账号或密码错误",
        )
    if user.status != "active":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="管理员账号已被停用",
        )

    user.last_seen_at = datetime.now(timezone.utc)
    await db.commit()

    token = create_access_token(
        user, timedelta(hours=settings.admin_token_expire_hours)
    )
    return AdminTokenResponse(
        access_token=token,
        expires_in=settings.admin_token_expire_hours * 3600,
        user=public_user_out(user),
    )


@router.post("/register", response_model=RegisterResponse)
async def register(
    payload: RegisterRequest,
    db: Annotated[AsyncSession, Depends(get_db)],
) -> RegisterResponse:
    if await is_service_terminated(db):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台服务已终止，暂时无法使用",
        )
    info = payload.device
    nickname = payload.nickname.strip()
    username = payload.username.strip()
    if not nickname:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="昵称不能为空")
    if not username:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="账号不能为空")

    device_key = _device_key_from(info)
    now = datetime.now(timezone.utc)

    # 账号唯一；忘记密码时请重新注册一个新账号（不提供重置密码）
    name_result = await db.execute(select(User).where(User.username == username))
    if name_result.scalar_one_or_none() is not None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="该账号已被占用，请换一个账号",
        )

    is_platform = payload.role == "platform"
    review_status = "pending" if is_platform else "approved"
    user = User(
        device_key=None,
        username=username,
        password_hash=hash_password(payload.password),
        nickname=nickname,
        role=payload.role,
        status="active",
        is_shadow=False,
        token_version=0,
        last_seen_at=now,
        gender=payload.gender if is_platform else None,
        age=payload.age if is_platform else None,
        id_card_front_url=encrypt_text(payload.id_card_front_url) if is_platform else None,
        id_card_back_url=encrypt_text(payload.id_card_back_url) if is_platform else None,
        review_status=review_status,
    )
    db.add(user)
    await db.flush()
    await _upsert_device(db, user, device_key, info)
    await db.commit()
    await db.refresh(user)

    message = (
        "注册信息已提交，请等待管理员审核通过后再登录"
        if is_platform
        else "注册成功，请登录"
    )
    return RegisterResponse(
        role=payload.role,
        review_status=review_status,
        message=message,
    )

@router.post("/login", response_model=TokenResponse)
async def login(
    payload: LoginRequest,
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TokenResponse:
    if await is_service_terminated(db):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台服务已终止，暂时无法使用",
        )
    info = payload.device
    username = payload.username.strip()
    device_key = _device_key_from(info)

    result = await db.execute(select(User).where(User.username == username))
    user = result.scalar_one_or_none()
    if user is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="账号不存在，请先注册",
        )
    if user.status != "active":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="账号已被封禁，请联系平台管理员",
        )
    if user.role == "super_admin":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="管理员请使用管理入口登录",
        )
    if not user.password_hash:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="该账号尚未设置密码，请重新注册",
        )
    if not verify_password(payload.password, user.password_hash):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="账号或密码错误",
        )
    if user.role == "platform" and user.review_status != "approved":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台账号正在审核中，请等待管理员审核通过后再登录",
        )

    now = datetime.now(timezone.utc)
    user.last_seen_at = now
    await _upsert_device(db, user, device_key, info)
    await db.commit()
    await db.refresh(user)

    token = create_access_token(user, timedelta(days=settings.access_token_expire_days))
    return TokenResponse(
        access_token=token,
        expires_in=access_token_seconds(settings.access_token_expire_days),
        user=public_user_out(user),
        default_group_id=None,
    )