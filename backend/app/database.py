from __future__ import annotations

import logging
from typing import AsyncIterator

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.orm import DeclarativeBase

from app.config import settings


logger = logging.getLogger(__name__)


class Base(DeclarativeBase):
    pass


engine = create_async_engine(
    settings.database_url,
    pool_pre_ping=True,
    pool_size=10,
    max_overflow=20,
    echo=False,
)

SessionLocal = async_sessionmaker(
    bind=engine,
    class_=AsyncSession,
    expire_on_commit=False,
    autoflush=False,
)


async def get_db() -> AsyncIterator[AsyncSession]:
    async with SessionLocal() as session:
        try:
            yield session
        except Exception:
            await session.rollback()
            raise


# 轻量迁移：create_all 不会给已存在的表补列，这里用幂等 DDL 补齐用户表的新字段。
_USER_MIGRATIONS = (
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS gender varchar(8)",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS age integer",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS id_card_front_url varchar(512)",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS id_card_back_url varchar(512)",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS review_status varchar(16) NOT NULL DEFAULT 'approved'",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS height integer",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS weight integer",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS hobbies varchar(255)",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS bio text",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS bio_images jsonb",
    "ALTER TABLE conversation_members ADD COLUMN IF NOT EXISTS hidden boolean NOT NULL DEFAULT false",
    "ALTER TABLE messages ADD COLUMN IF NOT EXISTS thumb_url varchar(512)",
)


_DEFAULT_GROUP_SUFFIX = "（已停用）"


async def _retire_default_groups(conn) -> None:
    """把历史默认群移出所有用户的会话列表，保留消息供管理员后续处理。"""
    result = await conn.execute(
        text("SELECT id, title FROM conversations WHERE is_default = true")
    )
    rows = result.all()
    for conversation_id, title in rows:
        await conn.execute(
            text("DELETE FROM conversation_members WHERE conversation_id = :cid"),
            {"cid": conversation_id},
        )
        new_title = title or "默认群聊"
        if not new_title.endswith(_DEFAULT_GROUP_SUFFIX):
            new_title = new_title[:120] + _DEFAULT_GROUP_SUFFIX
        await conn.execute(
            text(
                "UPDATE conversations SET is_default = false, title = :title "
                "WHERE id = :cid"
            ),
            {"title": new_title, "cid": conversation_id},
        )
    if rows:
        logger.info("retired %s legacy default group(s)", len(rows))


async def init_db() -> None:
    from app import models  # noqa: F401  (register tables)

    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
        for stmt in _USER_MIGRATIONS:
            await conn.execute(text(stmt))
        await _retire_default_groups(conn)


async def close_db() -> None:
    await engine.dispose()