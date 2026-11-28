from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import and_, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user
from app.models import Conversation, ConversationMember, Message, User
from app.schemas import (
    ConversationOut,
    DMCreateRequest,
    ReadUpdateRequest,
    UserOut,
)
from app.serializers import (
    conversation_to_out,
    conversation_to_out_fast,
    platform_service_user,
    public_user_out,
)
from app.services import (
    get_conversation_members,
    get_last_message,
    get_max_message_id,
    get_unread_count,
    get_member_ids,
    get_member_row,
    is_member,
    notify_conversation_changed,
)


router = APIRouter(prefix="/conversations", tags=["conversations"])


async def _conversation_out_for_user(
    db: AsyncSession,
    conversation: Conversation,
    user: User,
    member_last_read_id: int = 0,
) -> ConversationOut:
    members = await get_conversation_members(db, conversation.id)
    last_message = await get_last_message(db, conversation.id)
    unread = await get_unread_count(db, conversation.id, member_last_read_id)
    return conversation_to_out(conversation, user, members, last_message, unread)


@router.get("", response_model=list[ConversationOut])
async def list_conversations(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> list[ConversationOut]:
    # 一次查出会话、当前用户成员关系最后一条消息；避免按会话循环查询。
    result = await db.execute(
        select(Conversation, ConversationMember.last_read_id, Message)
        .join(
            ConversationMember,
            and_(
                ConversationMember.conversation_id == Conversation.id,
                ConversationMember.user_id == user.id,
            ),
        )
        .outerjoin(Message, Message.id == Conversation.last_message_id)
        .where(ConversationMember.hidden.is_(False))
        .order_by(Conversation.last_message_at.desc().nullslast(), Conversation.id.desc())
    )
    rows = result.all()
    if not rows:
        return []

    conversations = [row[0] for row in rows]
    last_messages = {row[0].id: row[2] for row in rows}
    conversation_ids = [conversation.id for conversation in conversations]

    # 一条聚合查询算出所有会话的未读数。
    unread_result = await db.execute(
        select(Message.conversation_id, func.count())
        .join(
            ConversationMember,
            and_(
                ConversationMember.conversation_id == Message.conversation_id,
                ConversationMember.user_id == user.id,
            ),
        )
        .where(
            Message.conversation_id.in_(conversation_ids),
            Message.id > ConversationMember.last_read_id,
            Message.deleted_at.is_(None),
        )
        .group_by(Message.conversation_id)
    )
    unread_counts = {cid: int(count) for cid, count in unread_result.all()}

    # 私聊只取对方一个用户，不再加载整个群成员列表。
    dm_ids = [c.id for c in conversations if c.conv_type == "dm"]
    peers: dict[int, User] = {}
    if dm_ids:
        peer_stmt = (
            select(ConversationMember.conversation_id, User)
            .join(User, User.id == ConversationMember.user_id)
            .where(
                ConversationMember.conversation_id.in_(dm_ids),
                ConversationMember.user_id != user.id,
            )
            .order_by(ConversationMember.conversation_id, User.id)
        )
        if user.role != "super_admin":
            peer_stmt = peer_stmt.where(User.is_shadow.is_(False))
        for conversation_id, peer in (await db.execute(peer_stmt)).all():
            peers.setdefault(conversation_id, peer)

    # 群聊只取成员数，不把 User 行拉回 Python。
    group_ids = [c.id for c in conversations if c.conv_type == "group"]
    member_counts: dict[int, int] = {}
    if group_ids:
        count_stmt = (
            select(ConversationMember.conversation_id, func.count())
            .join(User, User.id == ConversationMember.user_id)
            .where(ConversationMember.conversation_id.in_(group_ids))
            .group_by(ConversationMember.conversation_id)
        )
        if user.role != "super_admin":
            count_stmt = count_stmt.where(User.is_shadow.is_(False))
        member_counts = {
            conversation_id: int(count)
            for conversation_id, count in (await db.execute(count_stmt)).all()
        }

    output: list[ConversationOut] = []
    for conversation in conversations:
        last_message = last_messages.get(conversation.id)
        unread_count = unread_counts.get(conversation.id, 0)
        if conversation.conv_type == "dm":
            peer = peers.get(conversation.id)
            peer_out = public_user_out(peer) if peer else platform_service_user()
            title = peer_out.nickname
            member_count = 2
        else:
            peer_out = None
            title = conversation.title or "群聊"
            member_count = member_counts.get(conversation.id, 0)
        output.append(
            conversation_to_out_fast(
                conversation,
                title,
                peer_out,
                member_count,
                last_message,
                unread_count,
            )
        )
    return output


@router.post("/dm", response_model=ConversationOut, status_code=status.HTTP_201_CREATED)
async def create_dm(
    payload: DMCreateRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> ConversationOut:
    if user.role == "platform":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="平台用户不能主动发起会话",
        )
    if payload.target_user_id == user.id:
        raise HTTPException(status_code=400, detail="不能和自己创建会话")

    target = await db.get(User, payload.target_user_id)
    if (
        target is None
        or target.is_shadow
        or target.role == "super_admin"
        or target.status != "active"
        or target.review_status != "approved"
    ):
        raise HTTPException(status_code=404, detail="目标用户不存在")

    candidate_result = await db.execute(
        select(Conversation)
        .join(ConversationMember, ConversationMember.conversation_id == Conversation.id)
        .where(
            Conversation.conv_type == "dm",
            ConversationMember.user_id == user.id,
        )
    )
    for conversation in candidate_result.scalars().all():
        if await is_member(db, conversation.id, target.id):
            member = await get_member_row(db, conversation.id, user.id)
            return await _conversation_out_for_user(
                db,
                conversation,
                user,
                member.last_read_id if member else 0,
            )

    conversation = Conversation(
        conv_type="dm",
        title=None,
        initiator_id=user.id,
        owner_id=None,
    )
    db.add(conversation)
    await db.flush()
    db.add_all(
        [
            ConversationMember(
                conversation_id=conversation.id,
                user_id=user.id,
                member_role="member",
                last_read_id=0,
            ),
            ConversationMember(
                conversation_id=conversation.id,
                user_id=target.id,
                member_role="member",
                last_read_id=0,
            ),
        ]
    )
    await db.commit()
    await db.refresh(conversation)
    await notify_conversation_changed(db, conversation.id, [user.id, target.id])
    return await _conversation_out_for_user(db, conversation, user, 0)


@router.post("/group", status_code=status.HTTP_403_FORBIDDEN)
async def create_group_disabled(
    user: Annotated[User, Depends(get_current_user)],
) -> None:
    raise HTTPException(
        status_code=status.HTTP_403_FORBIDDEN,
        detail="普通用户不能创建群聊，群聊只能由超级管理员创建",
    )


@router.get("/{conversation_id}", response_model=ConversationOut)
async def get_conversation(
    conversation_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> ConversationOut:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    if user.role != "super_admin" and not await is_member(
        db, conversation_id, user.id
    ):
        raise HTTPException(status_code=403, detail="你不在该会话中")

    member = await get_member_row(db, conversation_id, user.id)
    return await _conversation_out_for_user(
        db, conversation, user, member.last_read_id if member else 0
    )


@router.get("/{conversation_id}/members", response_model=list[UserOut])
async def get_members(
    conversation_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> list[UserOut]:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    if user.role != "super_admin" and not await is_member(
        db, conversation_id, user.id
    ):
        raise HTTPException(status_code=403, detail="你不在该会话中")

    members = await get_conversation_members(db, conversation_id)
    if user.role == "super_admin":
        return [public_user_out(member) for member in members]
    if conversation.conv_type == "dm":
        others = [
            member
            for member in members
            if member.id != user.id and not member.is_shadow
        ]
        if others:
            return [public_user_out(member) for member in others]
        return [platform_service_user()]
    visible = [member for member in members if not member.is_shadow]
    if not visible:
        return [platform_service_user()]
    return [public_user_out(member) for member in visible]


@router.post("/{conversation_id}/members", status_code=status.HTTP_403_FORBIDDEN)
async def add_members_disabled(
    conversation_id: int,
    user: Annotated[User, Depends(get_current_user)],
) -> None:
    raise HTTPException(
        status_code=status.HTTP_403_FORBIDDEN,
        detail="普通用户不能拉人进群，群成员只能由超级管理员调整",
    )


@router.delete(
    "/{conversation_id}/members/{member_id}", status_code=status.HTTP_403_FORBIDDEN
)
async def remove_member_disabled(
    conversation_id: int,
    member_id: int,
    user: Annotated[User, Depends(get_current_user)],
) -> None:
    raise HTTPException(
        status_code=status.HTTP_403_FORBIDDEN,
        detail="普通用户不能移除群成员",
    )


@router.delete("/{conversation_id}")
async def delete_conversation(
    conversation_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    """删除聊天列表中的会话记录（删除当前用户在该会话中的成员关系）。"""
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    member = await get_member_row(db, conversation_id, user.id)
    if member is None:
        raise HTTPException(status_code=403, detail="你不在该会话中")

    member_ids = await get_member_ids(db, conversation_id)
    # 仅对当前用户隐藏该会话，保留对方会话与全部历史
    member.hidden = True
    await db.commit()
    await notify_conversation_changed(db, conversation_id, [user.id])
    return {"ok": True}


@router.post("/{conversation_id}/read")
async def mark_read(
    conversation_id: int,
    payload: ReadUpdateRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")

    member = await get_member_row(db, conversation_id, user.id)
    if member is None:
        raise HTTPException(status_code=403, detail="你不在该会话中")

    max_id = await get_max_message_id(db, conversation_id)
    new_value = min(payload.last_read_id, max_id)
    if new_value > member.last_read_id:
        member.last_read_id = new_value
        await db.commit()
    return {"ok": True, "last_read_id": member.last_read_id}