from __future__ import annotations

from typing import AsyncIterator

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.orm import DeclarativeBase

from app.config import settings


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
)


async def init_db() -> None:
    from app import models  # noqa: F401  (register tables)

    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
        for stmt in _USER_MIGRATIONS:
            await conn.execute(text(stmt))


async def close_db() -> None:
    await engine.dispose()