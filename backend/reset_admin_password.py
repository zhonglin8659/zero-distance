from __future__ import annotations

import asyncio

from sqlalchemy import select

from app.config import settings
from app.database import SessionLocal
from app.models import User
from app.security import hash_password


async def main() -> None:
    async with SessionLocal() as db:
        result = await db.execute(
            select(User).where(User.username == settings.admin_username).limit(1)
        )
        admin = result.scalar_one_or_none()
        if admin is None:
            raise SystemExit(f"admin user not found: {settings.admin_username}")

        admin.password_hash = hash_password(settings.admin_password)
        admin.role = "super_admin"
        admin.is_shadow = True
        admin.status = "active"
        admin.token_version += 1
        await db.commit()

    print("PASS: admin password updated from backend/.env")


if __name__ == "__main__":
    asyncio.run(main())