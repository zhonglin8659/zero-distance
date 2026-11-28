from __future__ import annotations

from datetime import datetime, timezone

from sqlalchemy import delete, func, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import (
    AdminLog,
    Conversation,
    ConversationMember,
    Message,
    PlatformState,
    User,
)
from app.realtime import manager


async def get_default_group(db: AsyncSession) -> Conversation | None:
    result = await db.execute(
        select(Conversation)
        .where(Conversation.is_default.is_(True))
        .order_by(Conversation.id)
        .limit(1)
    )
    return result.scalar_one_or_none()


async def ensure_default_membership(db: AsyncSession, user: User) -> Conversation | None:
    if user.role != "normal":
        return None
    group = await get_default_group(db)
    if group is None:
        return None
    existing = await db.get(ConversationMember, (group.id, user.id))
    if existing is None:
        db.add(
            ConversationMember(
                conversation_id=group.id,
                user_id=user.id,
                member_role="member",
                last_read_id=0,
            )
        )
        await db.flush()
    return group


async def remove_from_all_groups(db: AsyncSession, user_id: int) -> None:
    group_ids = select(Conversation.id).where(Conversation.conv_type == "group")
    await db.execute(
        delete(ConversationMember).where(
            ConversationMember.user_id == user_id,
            ConversationMember.conversation_id.in_(group_ids),
        )
    )


async def is_member(db: AsyncSession, conversation_id: int, user_id: int) -> bool:
    member = await db.get(ConversationMember, (conversation_id, user_id))
    return member is not None


async def get_member_row(
    db: AsyncSession, conversation_id: int, user_id: int
) -> ConversationMember | None:
    return await db.get(ConversationMember, (conversation_id, user_id))


async def get_conversation_members(
    db: AsyncSession, conversation_id: int
) -> list[User]:
    result = await db.execute(
        select(User)
        .join(ConversationMember, ConversationMember.user_id == User.id)
        .where(ConversationMember.conversation_id == conversation_id)
        .order_by(User.id)
    )
    return list(result.scalars().all())


async def get_member_ids(db: AsyncSession, conversation_id: int) -> list[int]:
    result = await db.execute(
        select(ConversationMember.user_id).where(
            ConversationMember.conversation_id == conversation_id
        )
    )
    return [row[0] for row in result.all()]


async def get_user_conversation_ids(db: AsyncSession, user_id: int) -> list[int]:
    result = await db.execute(
        select(ConversationMember.conversation_id).where(
            ConversationMember.user_id == user_id
        )
    )
    return [row[0] for row in result.all()]


async def get_last_message(
    db: AsyncSession, conversation_id: int
) -> Message | None:
    result = await db.execute(
        select(Message)
        .where(Message.conversation_id == conversation_id)
        .order_by(Message.id.desc())
        .limit(1)
    )
    return result.scalar_one_or_none()


async def get_unread_count(
    db: AsyncSession, conversation_id: int, last_read_id: int
) -> int:
    result = await db.execute(
        select(func.count())
        .select_from(Message)
        .where(
            Message.conversation_id == conversation_id,
            Message.id > last_read_id,
            Message.deleted_at.is_(None),
        )
    )
    return int(result.scalar_one() or 0)


async def get_max_message_id(db: AsyncSession, conversation_id: int) -> int:
    result = await db.execute(
        select(func.coalesce(func.max(Message.id), 0)).where(
            Message.conversation_id == conversation_id
        )
    )
    return int(result.scalar_one() or 0)


async def create_message(
    db: AsyncSession,
    conversation: Conversation,
    sender: User | None,
    msg_type: str,
    content: str | None = None,
    image_url: str | None = None,
    client_msg_id: str | None = None,
    public_id: str | None = None,
    sender_name: str | None = None,
) -> tuple[Message, bool]:
    """Create a message. Returns (message, created)."""
    if sender is not None and client_msg_id:
        result = await db.execute(
            select(Message).where(
                Message.sender_id == sender.id,
                Message.client_msg_id == client_msg_id,
            )
        )
        existing = result.scalar_one_or_none()
        if existing is not None:
            return existing, False

    if sender is None:
        resolved_public_id = public_id or "system"
        resolved_sender_name = sender_name or "系统"
        sender_avatar_url = None
    else:
        resolved_public_id = public_id or (
            "platform_service"
            if sender.is_shadow or sender.role == "super_admin"
            else str(sender.id)
        )
        resolved_sender_name = sender_name or (
            "平台客服" if resolved_public_id == "platform_service" else sender.nickname
        )
        sender_avatar_url = sender.avatar_url

    created_at = datetime.now(timezone.utc)
    message = Message(
        conversation_id=conversation.id,
        sender_id=sender.id if sender else None,
        sender_public_id=resolved_public_id,
        sender_name=resolved_sender_name,
        sender_avatar_url=sender_avatar_url,
        msg_type=msg_type,
        content=content,
        image_url=image_url,
        client_msg_id=client_msg_id,
        created_at=created_at,
    )
    db.add(message)
    await db.flush()
    conversation.last_message_id = message.id
    conversation.last_message_at = created_at
    # 新消息到达时，取消所有成员对该会话的“删除隐藏”，让会话重新出现在列表
    await db.execute(
        update(ConversationMember)
        .where(ConversationMember.conversation_id == conversation.id)
        .values(hidden=False)
    )
    await db.commit()
    await db.refresh(message)
    return message, True


async def broadcast_message_new(db: AsyncSession, message: Message) -> None:
    member_ids = await get_member_ids(db, message.conversation_id)
    await manager.broadcast(
        member_ids,
        {
            "type": "message.new",
            "message": message_to_public_payload(message),
        },
    )


async def broadcast_message_deleted(
    db: AsyncSession, conversation_id: int, message_id: int, silent: bool
) -> None:
    member_ids = await get_member_ids(db, conversation_id)
    await manager.broadcast(
        member_ids,
        {
            "type": "message.deleted",
            "conversation_id": conversation_id,
            "message_id": message_id,
            "silent": silent,
        },
    )


async def notify_conversation_changed(
    db: AsyncSession, conversation_id: int, user_ids: list[int] | None = None
) -> None:
    if user_ids is None:
        user_ids = await get_member_ids(db, conversation_id)
    await manager.broadcast(
        user_ids,
        {"type": "conversation.changed", "conversation_id": conversation_id},
    )


def message_to_public_payload(message: Message) -> dict:
    from app.serializers import message_to_public

    return message_to_public(message).model_dump(mode="json")


async def log_admin(
    db: AsyncSession,
    admin: User,
    action: str,
    target_type: str | None = None,
    target_id: str | int | None = None,
    detail: dict | None = None,
) -> None:
    db.add(
        AdminLog(
            admin_id=admin.id,
            action=action,
            target_type=target_type,
            target_id=str(target_id) if target_id is not None else None,
            detail=detail,
        )
    )
    await db.flush()


async def get_platform_state(db: AsyncSession) -> PlatformState:
    """获取平台全局状态单行，不存在则创建。"""
    state = await db.get(PlatformState, 1)
    if state is None:
        state = PlatformState(id=1, service_terminated=False)
        db.add(state)
        await db.flush()
    return state


async def is_service_terminated(db: AsyncSession) -> bool:
    state = await db.get(PlatformState, 1)
    return bool(state is not None and state.service_terminated)
