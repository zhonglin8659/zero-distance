from __future__ import annotations

import logging

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.models import Conversation, User
from app.security import hash_password


logger = logging.getLogger(__name__)


async def seed_defaults(db: AsyncSession) -> None:
    result = await db.execute(
        select(Conversation).where(Conversation.is_default.is_(True)).limit(1)
    )
    default_group = result.scalar_one_or_none()
    if default_group is None:
        default_group = Conversation(
            conv_type="group",
            title=settings.default_group_title,
            is_default=True,
            owner_id=None,
            initiator_id=None,
        )
        db.add(default_group)
        await db.flush()
        logger.info("created default group id=%s", default_group.id)
    elif default_group.title != settings.default_group_title:
        default_group.title = settings.default_group_title

    result = await db.execute(
        select(User).where(User.username == settings.admin_username).limit(1)
    )
    admin = result.scalar_one_or_none()
    if admin is None:
        admin = User(
            username=settings.admin_username,
            password_hash=hash_password(settings.admin_password),
            nickname="平台管理员",
            role="super_admin",
            status="active",
            is_shadow=True,
            token_version=0,
        )
        db.add(admin)
        await db.flush()
        logger.info("created super admin username=%s", settings.admin_username)
    else:
        if admin.role != "super_admin" or not admin.is_shadow:
            logger.warning(
                "existing admin username is not a shadow super_admin; leaving it unchanged"
            )

    await db.commit()