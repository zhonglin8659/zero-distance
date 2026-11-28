from __future__ import annotations

import asyncio

from sqlalchemy import delete, select

from app.database import SessionLocal
from app.models import AdminLog, Conversation, ConversationMember, Device, Message, User


async def main() -> None:
    async with SessionLocal() as db:
        default_result = await db.execute(
            select(Conversation).where(Conversation.is_default.is_(True)).limit(1)
        )
        default_group = default_result.scalar_one_or_none()

        await db.execute(delete(Message))
        await db.execute(delete(ConversationMember))
        await db.execute(delete(Conversation).where(Conversation.is_default.is_(False)))
        await db.execute(delete(Device))
        await db.execute(delete(AdminLog))
        await db.execute(delete(User).where(User.role != "super_admin"))

        if default_group is not None:
            default_group.last_message_id = None
            default_group.last_message_at = None

        await db.commit()

    print("PASS: development data reset (admin and default group kept)")


if __name__ == "__main__":
    asyncio.run(main())