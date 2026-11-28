from __future__ import annotations

import asyncio

from sqlalchemy import delete

from app.database import SessionLocal
from app.models import AdminLog, Conversation, ConversationMember, Device, Message, User


async def main() -> None:
    async with SessionLocal() as db:
        await db.execute(delete(Message))
        await db.execute(delete(ConversationMember))
        await db.execute(delete(Conversation))
        await db.execute(delete(Device))
        await db.execute(delete(AdminLog))
        await db.execute(delete(User).where(User.role != "super_admin"))
        await db.commit()

    print("PASS: development data reset (admin kept)")


if __name__ == "__main__":
    asyncio.run(main())