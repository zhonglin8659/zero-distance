from __future__ import annotations

from app.models import Conversation, Device, Message, Transaction, User
from app.schemas import (
    AdminMessageOut,
    AdminUserDetailOut,
    AdminUserOut,
    ConversationOut,
    DeviceOut,
    MessageOut,
    TransactionOut,
    UserOut,
)


PLATFORM_SERVICE_NAME = "平台客服"
PLATFORM_SERVICE_ROLE = "platform_service"


def public_user_out(user: User) -> UserOut:
    return UserOut(
        id=user.id,
        nickname=user.nickname,
        avatar_url=user.avatar_url,
        role=user.role,
    )


def platform_service_user() -> UserOut:
    return UserOut(
        id=0,
        nickname=PLATFORM_SERVICE_NAME,
        avatar_url=None,
        role=PLATFORM_SERVICE_ROLE,
    )


def message_to_public(message: Message) -> MessageOut:
    deleted = message.deleted_at is not None
    sender_id = None if message.sender_public_id == "platform_service" else message.sender_id
    return MessageOut(
        id=message.id,
        conversation_id=message.conversation_id,
        sender_id=sender_id,
        sender_name=message.sender_name,
        sender_avatar_url=message.sender_avatar_url,
        type=message.msg_type,
        content=None if deleted else message.content,
        image_url=None if deleted else message.image_url,
        thumb_url=None if deleted else message.thumb_url,
        client_msg_id=message.client_msg_id,
        created_at=message.created_at,
        deleted=deleted,
    )


def message_to_admin(message: Message) -> AdminMessageOut:
    return AdminMessageOut(
        id=message.id,
        conversation_id=message.conversation_id,
        sender_id=message.sender_id,
        sender_public_id=message.sender_public_id,
        sender_name=message.sender_name,
        sender_avatar_url=message.sender_avatar_url,
        type=message.msg_type,
        content=message.content,
        image_url=message.image_url,
        thumb_url=message.thumb_url,
        client_msg_id=message.client_msg_id,
        created_at=message.created_at,
        deleted=message.deleted_at is not None,
        deleted_at=message.deleted_at,
        deleted_by=message.deleted_by,
        deleted_silent=message.deleted_silent,
    )


def conversation_to_out(
    conversation: Conversation,
    current_user: User,
    members: list[User],
    last_message: Message | None,
    unread_count: int,
) -> ConversationOut:
    viewer_is_admin = current_user.role == "super_admin"
    visible_members = members if viewer_is_admin else [m for m in members if not m.is_shadow]

    title = conversation.title or "群聊"
    peer: UserOut | None = None

    if conversation.conv_type == "dm":
        others = [m for m in members if m.id != current_user.id]
        if viewer_is_admin:
            other = others[0] if others else None
            peer = public_user_out(other) if other else None
        else:
            visible_others = [m for m in others if not m.is_shadow]
            peer = public_user_out(visible_others[0]) if visible_others else platform_service_user()
        title = peer.nickname if peer else PLATFORM_SERVICE_NAME

    return ConversationOut(
        id=conversation.id,
        type=conversation.conv_type,
        title=title,
        peer=peer,
        member_count=2 if conversation.conv_type == "dm" else len(visible_members),
        unread_count=max(0, unread_count),
        created_at=conversation.created_at,
        last_message=message_to_public(last_message) if last_message else None,
    )


def conversation_to_out_fast(
    conversation: Conversation,
    title: str,
    peer: UserOut | None,
    member_count: int,
    last_message: Message | None,
    unread_count: int,
) -> ConversationOut:
    """Build a conversation row without loading all members (list endpoint)."""
    return ConversationOut(
        id=conversation.id,
        type=conversation.conv_type,
        title=title,
        peer=peer,
        member_count=member_count,
        unread_count=max(0, unread_count),
        created_at=conversation.created_at,
        last_message=message_to_public(last_message) if last_message else None,
    )


def admin_user_out(user: User) -> AdminUserOut:
    return AdminUserOut(
        id=user.id,
        nickname=user.nickname,
        avatar_url=user.avatar_url,
        role=user.role,
        status=user.status,
        review_status=user.review_status,
        is_shadow=user.is_shadow,
        device_key=user.device_key,
        ban_reason=user.ban_reason,
        created_at=user.created_at,
        last_seen_at=user.last_seen_at,
    )


def admin_user_detail_out(user: User, devices: list[Device]) -> AdminUserDetailOut:
    base = admin_user_out(user)
    return AdminUserDetailOut(
        **base.model_dump(),
        devices=[DeviceOut.model_validate(device) for device in devices],
    )


def transaction_to_out(
    tx: Transaction,
    initiator: User | None,
    payer: User | None,
) -> TransactionOut:
    return TransactionOut(
        id=tx.id,
        conversation_id=tx.conversation_id,
        initiator_id=tx.initiator_id or 0,
        initiator_nickname=initiator.nickname if initiator else "",
        initiator_avatar_url=initiator.avatar_url if initiator else None,
        payer_id=tx.payer_id or 0,
        payer_nickname=payer.nickname if payer else "",
        payer_avatar_url=payer.avatar_url if payer else None,
        amount_cents=tx.amount_cents,
        status=tx.status,
        payment_method=tx.payment_method,
        qr_image_url=tx.qr_image_url,
        qr_note=tx.qr_note,
        created_at=tx.created_at,
        updated_at=tx.updated_at,
        accepted_at=tx.accepted_at,
        paid_at=tx.paid_at,
        rejected_at=tx.rejected_at,
    )
