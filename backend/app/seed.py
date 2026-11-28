from __future__ import annotations

import logging

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.models import User
from app.security import hash_password


logger = logging.getLogger(__name__)


async def seed_defaults(db: AsyncSession) -> None:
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