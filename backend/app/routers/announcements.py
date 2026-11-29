from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user, require_admin
from app.models import Announcement, User, utcnow
from app.schemas import AnnouncementCreateRequest, AnnouncementOut, AnnouncementUpdateRequest


router = APIRouter(tags=["announcements"])


def _out(a: Announcement) -> AnnouncementOut:
    return AnnouncementOut(
        id=a.id,
        audience=a.audience,
        content=a.content,
        status=a.status,
        created_at=a.created_at,
        published_at=a.published_at,
    )


@router.get("/announcements/active", response_model=AnnouncementOut | None)
async def active_announcement(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AnnouncementOut | None:
    """当前登录用户可见的公告：普通用户看 normal，平台用户看 platform。"""
    if user.role not in ("normal", "platform"):
        return None
    audience = "normal" if user.role == "normal" else "platform"
    result = await db.execute(
        select(Announcement)
        .where(Announcement.audience == audience, Announcement.status == "published")
        .order_by(Announcement.published_at.desc().nullslast(), Announcement.id.desc())
        .limit(1)
    )
    row = result.scalar_one_or_none()
    return _out(row) if row else None


@router.get("/admin/announcements", response_model=list[AnnouncementOut])
async def list_announcements(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    audience: str | None = Query(default=None, pattern="^(normal|platform)$"),
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[AnnouncementOut]:
    stmt = select(Announcement)
    if audience:
        stmt = stmt.where(Announcement.audience == audience)
    stmt = stmt.order_by(Announcement.id.desc()).limit(limit).offset(offset)
    result = await db.execute(stmt)
    return [_out(row) for row in result.scalars().all()]


@router.post(
    "/admin/announcements",
    response_model=AnnouncementOut,
    status_code=status.HTTP_201_CREATED,
)
async def create_announcement(
    payload: AnnouncementCreateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AnnouncementOut:
    content = payload.content.strip()
    if not content:
        raise HTTPException(status_code=400, detail="公告内容不能为空")
    row = Announcement(
        audience=payload.audience,
        content=content,
        status="stopped",
        created_by=admin.id,
    )
    db.add(row)
    await db.commit()
    await db.refresh(row)
    return _out(row)


@router.post("/admin/announcements/{announcement_id}/publish", response_model=AnnouncementOut)
async def publish_announcement(
    announcement_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AnnouncementOut:
    row = await db.get(Announcement, announcement_id)
    if row is None:
        raise HTTPException(status_code=404, detail="公告不存在")
    now = utcnow()
    # 同一受众只允许一条发布中，先停掉其它已发布公告
    await db.execute(
        update(Announcement)
        .where(
            Announcement.audience == row.audience,
            Announcement.status == "published",
            Announcement.id != row.id,
        )
        .values(status="stopped", updated_at=now)
    )
    row.status = "published"
    row.published_at = now
    row.updated_at = now
    await db.commit()
    await db.refresh(row)
    return _out(row)


@router.patch("/admin/announcements/{announcement_id}", response_model=AnnouncementOut)
async def update_announcement(
    announcement_id: int,
    payload: AnnouncementUpdateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AnnouncementOut:
    row = await db.get(Announcement, announcement_id)
    if row is None:
        raise HTTPException(status_code=404, detail="公告不存在")
    content = payload.content.strip()
    if not content:
        raise HTTPException(status_code=400, detail="公告内容不能为空")
    row.content = content
    row.updated_at = utcnow()
    await db.commit()
    await db.refresh(row)
    return _out(row)


@router.delete("/admin/announcements/{announcement_id}")
async def delete_announcement(
    announcement_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    row = await db.get(Announcement, announcement_id)
    if row is None:
        raise HTTPException(status_code=404, detail="公告不存在")
    await db.delete(row)
    await db.commit()
    return {"ok": True}


@router.post("/admin/announcements/{announcement_id}/stop", response_model=AnnouncementOut)
async def stop_announcement(
    announcement_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AnnouncementOut:
    row = await db.get(Announcement, announcement_id)
    if row is None:
        raise HTTPException(status_code=404, detail="公告不存在")
    if row.status == "published":
        row.status = "stopped"
        row.updated_at = utcnow()
        await db.commit()
        await db.refresh(row)
    return _out(row)
