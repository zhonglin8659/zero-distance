from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user
from app.models import User
from app.schemas import (
    PasswordChangeRequest,
    PlatformCardOut,
    ProfileUpdateRequest,
    UserMeOut,
    UserOut,
)
from app.security import hash_password, verify_password
from app.serializers import public_user_out


router = APIRouter(prefix="/users", tags=["users"])


def _user_me_out(user: User) -> UserMeOut:
    return UserMeOut(
        id=user.id,
        nickname=user.nickname,
        avatar_url=user.avatar_url,
        role=user.role,
        status=user.status,
        username=user.username,
        gender=user.gender,
        age=user.age,
        height=user.height,
        weight=user.weight,
        hobbies=user.hobbies,
        bio=user.bio,
        bio_images=user.bio_images,
        created_at=user.created_at,
    )


def _platform_card_out(user: User) -> PlatformCardOut:
    return PlatformCardOut(
        id=user.id,
        nickname=user.nickname,
        avatar_url=user.avatar_url,
        gender=user.gender,
        age=user.age,
        height=user.height,
        weight=user.weight,
        hobbies=user.hobbies,
        bio=user.bio,
        bio_images=user.bio_images,
    )


@router.get("/me", response_model=UserMeOut)
async def get_me(
    user: Annotated[User, Depends(get_current_user)],
) -> UserMeOut:
    return _user_me_out(user)


@router.patch("/me", response_model=UserMeOut)
async def update_me(
    payload: ProfileUpdateRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> UserMeOut:
    data = payload.model_dump(exclude_unset=True)
    if "nickname" in data and data["nickname"] is not None:
        data["nickname"] = data["nickname"].strip()
        if not data["nickname"]:
            raise HTTPException(status_code=400, detail="昵称不能为空")
    if "avatar_url" in data and data["avatar_url"] == "":
        data["avatar_url"] = None
    for key, value in data.items():
        setattr(user, key, value)
    await db.commit()
    await db.refresh(user)
    return _user_me_out(user)


@router.post("/me/password")
async def change_password(
    payload: PasswordChangeRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    if not user.password_hash or not verify_password(payload.old_password, user.password_hash):
        raise HTTPException(status_code=400, detail="原密码错误")
    user.password_hash = hash_password(payload.new_password)
    await db.commit()
    return {"ok": True}


@router.get("/directory", response_model=list[UserOut])
async def directory(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=64),
    limit: int = Query(default=50, ge=1, le=100),
) -> list[UserOut]:
    if user.role == "platform":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台用户不能搜索或主动联系其他用户",
        )
    if user.role == "super_admin":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="管理员请使用管理接口",
        )

    stmt = select(User).where(
        User.id != user.id,
        User.is_shadow.is_(False),
        User.status == "active",
        User.review_status == "approved",
        User.role.in_(("normal", "platform")),
    )
    if q:
        stmt = stmt.where(User.nickname.ilike(f"%{q.strip()}%"))
    stmt = stmt.order_by(User.role.desc(), User.id).limit(limit)
    result = await db.execute(stmt)
    return [public_user_out(row) for row in result.scalars().all()]


@router.get("/city", response_model=list[PlatformCardOut])
async def city_users(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=64),
    gender: str | None = Query(default=None, max_length=8),
    min_age: int | None = Query(default=None, ge=1, le=120),
    max_age: int | None = Query(default=None, ge=1, le=120),
    limit: int = Query(default=200, ge=1, le=500),
) -> list[PlatformCardOut]:
    """同城：普通用户可见的已审核通过平台用户列表，支持筛选。"""
    if user.role != "normal":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="只有普通用户可以浏览同城",
        )
    stmt = select(User).where(
        User.role == "platform",
        User.status == "active",
        User.review_status == "approved",
        User.is_shadow.is_(False),
    )
    if gender in ("male", "female"):
        stmt = stmt.where(User.gender == gender)
    if min_age is not None:
        stmt = stmt.where(User.age.is_not(None), User.age >= min_age)
    if max_age is not None:
        stmt = stmt.where(User.age.is_not(None), User.age <= max_age)
    if q:
        like = f"%{q.strip()}%"
        stmt = stmt.where(
            or_(
                User.nickname.ilike(like),
                User.hobbies.ilike(like),
                User.bio.ilike(like),
            )
        )
    stmt = stmt.order_by(User.id.desc()).limit(limit)
    result = await db.execute(stmt)
    rows = list(result.scalars().all())
    return [_platform_card_out(row) for row in rows]


@router.get("/{user_id}/card", response_model=PlatformCardOut)
async def get_user_platform_card(
    user_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PlatformCardOut:
    """按用户 ID 返回平台用户资料卡（用户端从会话进入平台用户主页使用）。"""
    if user.role != "normal":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="当前角色不能查看用户资料",
        )
    target = await db.get(User, user_id)
    if (
        target is None
        or target.is_shadow
        or target.role != "platform"
        or target.status != "active"
        or target.review_status != "approved"
    ):
        raise HTTPException(status_code=404, detail="用户不存在")
    return _platform_card_out(target)


@router.get("/{user_id}", response_model=UserOut)
async def get_user(
    user_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> UserOut:
    if user.role != "normal":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="当前角色不能查看用户资料",
        )
    target = await db.get(User, user_id)
    if (
        target is None
        or target.is_shadow
        or target.role not in ("normal", "platform")
        or target.status != "active"
        or target.review_status != "approved"
    ):
        raise HTTPException(status_code=404, detail="用户不存在")
    return public_user_out(target)