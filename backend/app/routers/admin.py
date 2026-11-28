from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import require_admin
from app.models import (
    AdminLog,
    Conversation,
    ConversationMember,
    Device,
    Message,
    PlatformState,
    User,
)
from app.realtime import manager
from app.security import verify_password
from app.schemas import (
    AdminConversationOverviewOut,
    AdminLogOut,
    AdminMessageCreateRequest,
    AdminMessageOut,
    AdminUserDetailOut,
    AdminUserOut,
    BanRequest,
    PlatformServiceStatusOut,
    ServiceTerminateRequest,
    ConversationOut,
    ConversationParticipantOut,
    GroupCreateRequest,
    MemberAddRequest,
    RoleUpdateRequest,
    UserOut,
)
from app.serializers import (
    admin_user_detail_out,
    admin_user_out,
    conversation_to_out,
    message_to_admin,
    public_user_out,
)
from app.services import (
    broadcast_message_deleted,
    broadcast_message_new,
    create_message,
    ensure_default_membership,
    get_conversation_members,
    get_last_message,
    get_max_message_id,
    get_unread_count,
    get_member_ids,
    get_member_row,
    get_platform_state,
    is_member,
    log_admin,
    notify_conversation_changed,
    remove_from_all_groups,
)


router = APIRouter(prefix="/admin", tags=["admin"])


async def _get_user(db: AsyncSession, user_id: int) -> User:
    user = await db.get(User, user_id)
    if user is None:
        raise HTTPException(status_code=404, detail="用户不存在")
    return user


async def _get_conversation(db: AsyncSession, conversation_id: int) -> Conversation:
    conversation = await db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    return conversation


async def _admin_conversation_out(
    db: AsyncSession,
    conversation: Conversation,
    admin: User,
    last_read_id: int = 0,
) -> ConversationOut:
    members = await get_conversation_members(db, conversation.id)
    last_message = await get_last_message(db, conversation.id)
    return conversation_to_out(
        conversation,
        admin,
        members,
        last_message,
        await get_unread_count(db, conversation.id, last_read_id),
    )


@router.get("/users", response_model=list[AdminUserOut])
async def list_users(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=64),
    role: str | None = Query(default=None, pattern="^(normal|platform|super_admin)$"),
    user_status: str | None = Query(
        default=None, alias="status", pattern="^(active|banned)$"
    ),
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[AdminUserOut]:
    stmt = select(User)
    if q:
        pattern = f"%{q.strip()}%"
        stmt = stmt.where(
            User.nickname.ilike(pattern) | User.username.ilike(pattern)
        )
    if role:
        stmt = stmt.where(User.role == role)
    if user_status:
        stmt = stmt.where(User.status == user_status)
    stmt = stmt.order_by(User.id.desc()).limit(limit).offset(offset)
    result = await db.execute(stmt)
    return [admin_user_out(row) for row in result.scalars().all()]


@router.get("/users/{user_id}", response_model=AdminUserDetailOut)
async def user_detail(
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserDetailOut:
    user = await _get_user(db, user_id)
    result = await db.execute(
        select(Device).where(Device.user_id == user.id).order_by(Device.id.desc())
    )
    return admin_user_detail_out(user, list(result.scalars().all()))


@router.post("/users/{user_id}/ban", response_model=AdminUserOut)
async def ban_user(
    user_id: int,
    payload: BanRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserOut:
    target = await _get_user(db, user_id)
    if target.id == admin.id:
        raise HTTPException(status_code=400, detail="不能封禁自己")
    if target.role == "super_admin":
        raise HTTPException(status_code=400, detail="不能封禁超级管理员")

    target.status = "banned"
    target.ban_reason = payload.reason
    target.banned_at = datetime.now(timezone.utc)
    target.banned_by = admin.id
    target.token_version += 1
    await log_admin(
        db,
        admin,
        "ban_user",
        "user",
        target.id,
        {"reason": payload.reason, "nickname": target.nickname},
    )
    await db.commit()
    await manager.close_user(target.id, reason="banned")
    return admin_user_out(target)


@router.post("/users/{user_id}/unban", response_model=AdminUserOut)
async def unban_user(
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserOut:
    target = await _get_user(db, user_id)
    if target.status != "active":
        target.status = "active"
        target.ban_reason = None
        target.banned_at = None
        target.banned_by = None
        target.token_version += 1
        await log_admin(
            db, admin, "unban_user", "user", target.id, {"nickname": target.nickname}
        )
        await db.commit()
    return admin_user_out(target)


@router.post("/users/{user_id}/role", response_model=AdminUserOut)
async def update_role(
    user_id: int,
    payload: RoleUpdateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserOut:
    target = await _get_user(db, user_id)
    if target.id == admin.id:
        raise HTTPException(status_code=400, detail="不能修改自己的角色")
    if target.role == "super_admin":
        raise HTTPException(status_code=400, detail="不能修改超级管理员角色")
    if target.role == payload.role:
        return admin_user_out(target)

    old_role = target.role
    target.role = payload.role
    target.token_version += 1
    if payload.role == "platform":
        await remove_from_all_groups(db, target.id)
    else:
        await ensure_default_membership(db, target)

    await log_admin(
        db,
        admin,
        "update_role",
        "user",
        target.id,
        {"from": old_role, "to": payload.role, "nickname": target.nickname},
    )
    await db.commit()
    await manager.send_to_user(
        target.id, {"type": "role.changed", "role": payload.role}
    )
    await manager.close_user(target.id, reason="role_changed", event_type=None)
    return admin_user_out(target)


@router.post("/users/{user_id}/approve", response_model=AdminUserOut)
async def approve_platform_user(
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserOut:
    target = await _get_user(db, user_id)
    if target.role != "platform":
        raise HTTPException(status_code=400, detail="该用户不是平台用户")
    target.review_status = "approved"
    await log_admin(
        db, admin, "approve_platform", "user", target.id, {"nickname": target.nickname}
    )
    await db.commit()
    await db.refresh(target)
    return admin_user_out(target)


@router.post("/users/{user_id}/reject", response_model=AdminUserOut)
async def reject_platform_user(
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminUserOut:
    target = await _get_user(db, user_id)
    if target.role != "platform":
        raise HTTPException(status_code=400, detail="该用户不是平台用户")
    target.review_status = "rejected"
    await log_admin(
        db, admin, "reject_platform", "user", target.id, {"nickname": target.nickname}
    )
    await db.commit()
    await db.refresh(target)
    return admin_user_out(target)


@router.get("/groups", response_model=list[ConversationOut])
async def list_groups(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[ConversationOut]:
    result = await db.execute(
        select(Conversation)
        .where(Conversation.conv_type == "group")
        .order_by(Conversation.id.desc())
        .limit(limit)
        .offset(offset)
    )
    return [
        await _admin_conversation_out(db, conversation, admin)
        for conversation in result.scalars().all()
    ]


@router.post(
    "/groups", response_model=ConversationOut, status_code=status.HTTP_201_CREATED
)
async def create_group(
    payload: GroupCreateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> ConversationOut:
    title = payload.title.strip()
    if not title:
        raise HTTPException(status_code=400, detail="群名称不能为空")

    member_ids = list(dict.fromkeys(payload.member_ids))
    members: list[User] = []
    if member_ids:
        result = await db.execute(select(User).where(User.id.in_(member_ids)))
        found = {row.id: row for row in result.scalars().all()}
        for member_id in member_ids:
            member = found.get(member_id)
            if (
                member is None
                or member.is_shadow
                or member.role not in ("normal", "platform")
                or member.status != "active"
            ):
                raise HTTPException(
                    status_code=400,
                    detail=f"用户 {member_id} 不可加入群聊",
                )
            members.append(member)

    conversation = Conversation(
        conv_type="group",
        title=title,
        owner_id=admin.id,
        initiator_id=admin.id,
        is_default=False,
    )
    db.add(conversation)
    await db.flush()
    for member in members:
        db.add(
            ConversationMember(
                conversation_id=conversation.id,
                user_id=member.id,
                member_role="member",
                last_read_id=0,
            )
        )
    await db.flush()
    await log_admin(
        db,
        admin,
        "create_group",
        "conversation",
        conversation.id,
        {"title": title, "member_ids": member_ids},
    )
    await db.commit()

    await create_message(
        db,
        conversation,
        None,
        "system",
        content="群聊已创建",
        public_id="system",
        sender_name="系统",
    )
    await notify_conversation_changed(db, conversation.id, [m.id for m in members])
    return await _admin_conversation_out(db, conversation, admin)


@router.post(
    "/conversations/{conversation_id}/members", response_model=list[UserOut]
)
async def add_members(
    conversation_id: int,
    payload: MemberAddRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> list[UserOut]:
    conversation = await _get_conversation(db, conversation_id)
    if conversation.conv_type != "group":
        raise HTTPException(status_code=400, detail="只有群聊可以添加成员")

    user_ids = list(dict.fromkeys(payload.user_ids))
    result = await db.execute(select(User).where(User.id.in_(user_ids)))
    found = {row.id: row for row in result.scalars().all()}
    added: list[int] = []
    for user_id in user_ids:
        member = found.get(user_id)
        if (
            member is None
            or member.is_shadow
            or member.role not in ("normal", "platform")
            or member.status != "active"
        ):
            raise HTTPException(
                status_code=400, detail=f"用户 {user_id} 不可加入群聊"
            )
        if not await is_member(db, conversation_id, user_id):
            db.add(
                ConversationMember(
                    conversation_id=conversation_id,
                    user_id=user_id,
                    member_role="member",
                    last_read_id=0,
                )
            )
            added.append(user_id)

    if added:
        await log_admin(
            db,
            admin,
            "add_group_members",
            "conversation",
            conversation_id,
            {"user_ids": added},
        )
        await db.commit()
        await notify_conversation_changed(
            db, conversation_id, await get_member_ids(db, conversation_id)
        )

    members = await get_conversation_members(db, conversation_id)
    return [public_user_out(member) for member in members if not member.is_shadow]


@router.delete("/conversations/{conversation_id}/members/{user_id}")
async def remove_member(
    conversation_id: int,
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    conversation = await _get_conversation(db, conversation_id)
    if conversation.conv_type != "group":
        raise HTTPException(status_code=400, detail="只有群聊可以移除成员")

    member = await get_member_row(db, conversation_id, user_id)
    if member is None:
        raise HTTPException(status_code=404, detail="该用户不在群里")

    await db.delete(member)
    await log_admin(
        db,
        admin,
        "remove_group_member",
        "conversation",
        conversation_id,
        {"user_id": user_id},
    )
    await db.commit()
    await notify_conversation_changed(db, conversation_id, [user_id])
    return {"ok": True}


@router.delete("/groups/{conversation_id}")
async def dissolve_group(
    conversation_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    """解散群聊：删除群会话及其全部成员与消息（默认群聊不可解散）。"""
    conversation = await _get_conversation(db, conversation_id)
    if conversation.conv_type != "group":
        raise HTTPException(status_code=400, detail="只有群聊可以解散")
    if conversation.is_default:
        raise HTTPException(status_code=400, detail="默认群聊不能解散")

    member_ids = await get_member_ids(db, conversation_id)
    title = conversation.title
    await log_admin(
        db,
        admin,
        "dissolve_group",
        "conversation",
        conversation_id,
        {"title": title, "member_ids": member_ids},
    )
    await db.delete(conversation)
    await db.commit()
    await notify_conversation_changed(db, conversation_id, member_ids)
    return {"ok": True}


@router.get(
    "/dm-conversations", response_model=list[AdminConversationOverviewOut]
)
async def list_dm_conversations(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=64),
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[AdminConversationOverviewOut]:
    """列出用户之间的私聊记录（排除与管理员/影子账号相关的会话）。"""
    shadow_chat_ids = (
        select(ConversationMember.conversation_id)
        .join(User, User.id == ConversationMember.user_id)
        .where((User.is_shadow.is_(True)) | (User.role == "super_admin"))
    )
    stmt = (
        select(Conversation)
        .where(Conversation.conv_type == "dm")
        .where(~Conversation.id.in_(shadow_chat_ids))
    )
    if q and q.strip():
        pattern = f"%{q.strip()}%"
        match_ids = (
            select(ConversationMember.conversation_id)
            .join(User, User.id == ConversationMember.user_id)
            .where(User.nickname.ilike(pattern))
        )
        stmt = stmt.where(Conversation.id.in_(match_ids))
    stmt = (
        stmt.order_by(
            Conversation.last_message_at.desc().nullslast(),
            Conversation.id.desc(),
        )
        .limit(limit)
        .offset(offset)
    )
    result = await db.execute(stmt)
    output: list[AdminConversationOverviewOut] = []
    for conversation in result.scalars().all():
        members = await get_conversation_members(db, conversation.id)
        if len(members) < 2:
            continue
        last = await get_last_message(db, conversation.id)
        output.append(
            AdminConversationOverviewOut(
                id=conversation.id,
                type=conversation.conv_type,
                title=" ↔ ".join(m.nickname for m in members),
                participants=[
                    ConversationParticipantOut(
                        id=m.id,
                        nickname=m.nickname,
                        avatar_url=m.avatar_url,
                        role=m.role,
                    )
                    for m in members
                ],
                last_message=message_to_admin(last) if last else None,
                last_message_at=conversation.last_message_at,
                created_at=conversation.created_at,
            )
        )
    return output


@router.get(
    "/users/{user_id}/conversations", response_model=list[ConversationOut]
)
async def user_conversations(
    user_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> list[ConversationOut]:
    target = await _get_user(db, user_id)
    result = await db.execute(
        select(ConversationMember, Conversation)
        .join(Conversation, Conversation.id == ConversationMember.conversation_id)
        .where(ConversationMember.user_id == target.id)
        .order_by(Conversation.last_message_at.desc().nullslast(), Conversation.id.desc())
    )
    output: list[ConversationOut] = []
    for member, conversation in result.all():
        output.append(
            await _admin_conversation_out(
                db, conversation, admin, member.last_read_id
            )
        )
    return output


@router.get(
    "/conversations/{conversation_id}/messages",
    response_model=list[AdminMessageOut],
)
async def conversation_messages(
    conversation_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=100),
    before_id: int | None = Query(default=None, ge=1),
    limit: int = Query(default=100, ge=1, le=200),
) -> list[AdminMessageOut]:
    await _get_conversation(db, conversation_id)
    stmt = select(Message).where(Message.conversation_id == conversation_id)
    if q:
        stmt = stmt.where(Message.content.ilike(f"%{q.strip()}%"))
    if before_id is not None:
        stmt = stmt.where(Message.id < before_id)
    stmt = stmt.order_by(Message.id.desc()).limit(limit)
    result = await db.execute(stmt)
    rows = list(result.scalars().all())
    rows.reverse()
    return [message_to_admin(row) for row in rows]


@router.get("/messages", response_model=list[AdminMessageOut])
async def search_messages(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    q: str | None = Query(default=None, max_length=100),
    user_id: int | None = Query(default=None),
    conversation_id: int | None = Query(default=None),
    before_id: int | None = Query(default=None, ge=1),
    limit: int = Query(default=100, ge=1, le=200),
) -> list[AdminMessageOut]:
    stmt = select(Message)
    if conversation_id is not None:
        stmt = stmt.where(Message.conversation_id == conversation_id)
    if user_id is not None:
        stmt = stmt.where(
            Message.conversation_id.in_(
                select(ConversationMember.conversation_id).where(
                    ConversationMember.user_id == user_id
                )
            )
        )
    if q:
        stmt = stmt.where(Message.content.ilike(f"%{q.strip()}%"))
    if before_id is not None:
        stmt = stmt.where(Message.id < before_id)
    stmt = stmt.order_by(Message.id.desc()).limit(limit)
    result = await db.execute(stmt)
    return [message_to_admin(row) for row in result.scalars().all()]


@router.delete("/messages/{message_id}", response_model=AdminMessageOut)
async def delete_message(
    message_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    silent: bool = Query(default=True),
) -> AdminMessageOut:
    message = await db.get(Message, message_id)
    if message is None:
        raise HTTPException(status_code=404, detail="消息不存在")
    if message.deleted_at is None:
        message.deleted_at = datetime.now(timezone.utc)
        message.deleted_by = admin.id
        message.deleted_silent = silent
        await log_admin(
            db,
            admin,
            "delete_message",
            "message",
            message.id,
            {
                "conversation_id": message.conversation_id,
                "silent": silent,
            },
        )
        await db.commit()
        await broadcast_message_deleted(
            db, message.conversation_id, message.id, silent
        )
    return message_to_admin(message)


@router.post(
    "/users/{user_id}/message",
    response_model=AdminMessageOut,
    status_code=status.HTTP_201_CREATED,
)
async def send_admin_message(
    user_id: int,
    payload: AdminMessageCreateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> AdminMessageOut:
    target = await _get_user(db, user_id)
    if target.is_shadow or target.role == "super_admin":
        raise HTTPException(status_code=400, detail="不能给该账号发送平台消息")

    candidate_result = await db.execute(
        select(Conversation)
        .join(ConversationMember, ConversationMember.conversation_id == Conversation.id)
        .where(
            Conversation.conv_type == "dm",
            ConversationMember.user_id == admin.id,
        )
    )
    conversation: Conversation | None = None
    for candidate in candidate_result.scalars().all():
        if await is_member(db, candidate.id, target.id):
            conversation = candidate
            break

    if conversation is None:
        conversation = Conversation(
            conv_type="dm",
            title=None,
            initiator_id=admin.id,
            owner_id=None,
            is_default=False,
        )
        db.add(conversation)
        await db.flush()
        db.add_all(
            [
                ConversationMember(
                    conversation_id=conversation.id,
                    user_id=admin.id,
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

    content = payload.content.strip() if payload.content else None
    if payload.type == "text" and not content:
        raise HTTPException(status_code=400, detail="文字消息内容不能为空")

    message, _created = await create_message(
        db,
        conversation,
        admin,
        payload.type,
        content=content,
        image_url=payload.image_url,
        public_id="platform_service",
        sender_name="平台客服",
    )
    await broadcast_message_new(db, message)
    await log_admin(
        db,
        admin,
        "send_admin_message",
        "user",
        target.id,
        {"conversation_id": conversation.id, "message_id": message.id},
    )
    await db.commit()
    return message_to_admin(message)


@router.get("/audit-logs", response_model=list[AdminLogOut])
async def audit_logs(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[AdminLogOut]:
    result = await db.execute(
        select(AdminLog)
        .order_by(AdminLog.id.desc())
        .limit(limit)
        .offset(offset)
    )
    return [
        AdminLogOut(
            id=row.id,
            admin_id=row.admin_id,
            action=row.action,
            target_type=row.target_type,
            target_id=row.target_id,
            detail=row.detail,
            created_at=row.created_at,
        )
        for row in result.scalars().all()
    ]


@router.get("/service/status", response_model=PlatformServiceStatusOut)
async def service_status(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PlatformServiceStatusOut:
    state = await db.get(PlatformState, 1)
    if state is None:
        return PlatformServiceStatusOut(terminated=False, terminated_at=None)
    return PlatformServiceStatusOut(
        terminated=state.service_terminated, terminated_at=state.terminated_at
    )


@router.post("/service/terminate", response_model=PlatformServiceStatusOut)
async def terminate_service(
    payload: ServiceTerminateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PlatformServiceStatusOut:
    if not verify_password(payload.password, admin.password_hash):
        raise HTTPException(status_code=400, detail="管理员密码错误")

    now = datetime.now(timezone.utc)
    state = await get_platform_state(db)
    state.service_terminated = True
    state.terminated_at = now
    state.terminated_by = admin.id
    state.updated_at = now

    result = await db.execute(
        select(User).where(User.role != "super_admin", User.status == "active")
    )
    targets = list(result.scalars().all())
    for target in targets:
        target.status = "banned"
        target.ban_reason = "平台服务终止"
        target.banned_at = now
        target.banned_by = admin.id
        target.token_version += 1

    await log_admin(
        db,
        admin,
        "terminate_service",
        "platform",
        None,
        {"banned_users": len(targets)},
    )
    await db.commit()
    await manager.close_all_except({admin.id}, reason="service_terminated")
    return PlatformServiceStatusOut(terminated=True, terminated_at=now)


@router.post("/service/restore", response_model=PlatformServiceStatusOut)
async def restore_service(
    payload: ServiceTerminateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PlatformServiceStatusOut:
    if not verify_password(payload.password, admin.password_hash):
        raise HTTPException(status_code=400, detail="管理员密码错误")

    now = datetime.now(timezone.utc)
    state = await get_platform_state(db)
    state.service_terminated = False
    state.terminated_at = None
    state.terminated_by = None
    state.updated_at = now

    result = await db.execute(
        select(User).where(
            User.role != "super_admin",
            User.status == "banned",
            User.ban_reason == "平台服务终止",
        )
    )
    targets = list(result.scalars().all())
    for target in targets:
        target.status = "active"
        target.ban_reason = None
        target.banned_at = None
        target.banned_by = None
        target.token_version += 1

    await log_admin(
        db,
        admin,
        "restore_service",
        "platform",
        None,
        {"restored_users": len(targets)},
    )
    await db.commit()
    return PlatformServiceStatusOut(terminated=False, terminated_at=None)
