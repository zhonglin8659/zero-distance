from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user
from app.contact_filter import detect_contacts, describe_block
from app.models import Conversation, Message, User
from app.schemas import (
    DeletionOut,
    MessageCreateRequest,
    MessageOut,
    SyncResponse,
)
from app.serializers import message_to_public
from app.services import (
    broadcast_message_new,
    create_message,
    get_member_row,
    get_user_conversation_ids,
    is_cross_role_conversation,
)


router = APIRouter(tags=["messages"])


@router.post(
    "/conversations/{conversation_id}/messages",
    response_model=MessageOut,
    status_code=status.HTTP_201_CREATED,
)
async def send_message(
    conversation_id: int,
    payload: MessageCreateRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> MessageOut:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")

    member = await get_member_row(db, conversation_id, user.id)
    if member is None:
        raise HTTPException(status_code=403, detail="你不在该会话中")

    if user.role == "platform" and conversation.conv_type == "dm":
        prior_result = await db.execute(
            select(Message.id)
            .where(
                Message.conversation_id == conversation_id,
                Message.sender_id != user.id,
            )
            .limit(1)
        )
        if prior_result.scalar_one_or_none() is None:
            raise HTTPException(
                status_code=403,
                detail="平台用户不能主动发起会话，请等待普通用户先联系你",
            )

    content = payload.content.strip() if payload.content else None
    if payload.type == "text" and not content:
        raise HTTPException(status_code=400, detail="文字消息内容不能为空")

    if payload.type == "text" and content:
        if await is_cross_role_conversation(db, conversation_id):
            categories = detect_contacts(content)
            if categories:
                raise HTTPException(
                    status_code=status.HTTP_400_BAD_REQUEST,
                    detail=describe_block(categories),
                )

    message, created = await create_message(
        db,
        conversation,
        user,
        payload.type,
        content=content,
        image_url=payload.image_url,
        thumb_url=payload.thumb_url,
        client_msg_id=payload.client_msg_id,
    )
    if created:
        await broadcast_message_new(db, message)
    return message_to_public(message)


@router.get(
    "/conversations/{conversation_id}/messages",
    response_model=list[MessageOut],
)
async def list_messages(
    conversation_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
    before_id: int | None = Query(default=None, ge=1),
    limit: int = Query(default=50, ge=1, le=100),
) -> list[MessageOut]:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    if await get_member_row(db, conversation_id, user.id) is None:
        raise HTTPException(status_code=403, detail="你不在该会话中")

    stmt = select(Message).where(Message.conversation_id == conversation_id)
    if before_id is not None:
        stmt = stmt.where(Message.id < before_id)
    stmt = stmt.order_by(Message.id.desc()).limit(limit)
    result = await db.execute(stmt)
    rows = list(result.scalars().all())
    rows.reverse()
    return [message_to_public(row) for row in rows]


@router.get("/sync", response_model=SyncResponse)
async def sync_messages(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
    after_id: int = Query(default=0, ge=0),
    deleted_after: datetime | None = Query(default=None),
    limit: int = Query(default=500, ge=1, le=500),
) -> SyncResponse:
    conversation_ids = await get_user_conversation_ids(db, user.id)
    server_time = datetime.now(timezone.utc)
    if not conversation_ids:
        return SyncResponse(
            messages=[],
            deletions=[],
            last_id=after_id,
            server_time=server_time,
            has_more=False,
        )

    stmt = (
        select(Message)
        .where(
            Message.conversation_id.in_(conversation_ids),
            Message.id > after_id,
        )
        .order_by(Message.id.asc())
        .limit(limit + 1)
    )
    result = await db.execute(stmt)
    rows = list(result.scalars().all())
    has_more = len(rows) > limit
    rows = rows[:limit]
    last_id = rows[-1].id if rows else after_id

    deletions: list[DeletionOut] = []
    if deleted_after is not None:
        delete_result = await db.execute(
            select(Message.id, Message.conversation_id)
            .where(
                Message.conversation_id.in_(conversation_ids),
                Message.deleted_at.is_not(None),
                Message.deleted_at > deleted_after,
            )
            .order_by(Message.deleted_at.asc())
            .limit(500)
        )
        deletions = [
            DeletionOut(message_id=row[0], conversation_id=row[1])
            for row in delete_result.all()
        ]

    return SyncResponse(
        messages=[message_to_public(row) for row in rows],
        deletions=deletions,
        last_id=last_id,
        server_time=server_time,
        has_more=has_more,
    )