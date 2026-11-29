from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user, require_admin
from app.models import PaymentQrCode, User
from app.schemas import PaymentQrCreateRequest, PaymentQrOut, PaymentQrUpdateRequest


router = APIRouter(tags=["payments"])

METHOD_PATTERN = "^(wechat|alipay|other)$"


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _out(row: PaymentQrCode) -> PaymentQrOut:
    return PaymentQrOut(
        id=row.id,
        method=row.method,
        image_url=row.image_url,
        note=row.note,
        enabled=row.enabled,
        created_at=row.created_at,
    )


@router.get("/payment-qr/enabled", response_model=PaymentQrOut | None)
async def enabled_payment_qr(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
    method: str = Query(pattern=METHOD_PATTERN),
) -> PaymentQrOut | None:
    """返回指定收款方式当前启用的收款码（供用户扫码支付）。"""
    result = await db.execute(
        select(PaymentQrCode)
        .where(PaymentQrCode.method == method, PaymentQrCode.enabled.is_(True))
        .order_by(PaymentQrCode.id.desc())
        .limit(1)
    )
    row = result.scalar_one_or_none()
    return _out(row) if row else None


@router.get("/admin/payment-qr", response_model=list[PaymentQrOut])
async def list_payment_qr(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    method: str | None = Query(default=None, pattern=METHOD_PATTERN),
) -> list[PaymentQrOut]:
    stmt = select(PaymentQrCode)
    if method:
        stmt = stmt.where(PaymentQrCode.method == method)
    stmt = stmt.order_by(PaymentQrCode.id.desc())
    result = await db.execute(stmt)
    return [_out(row) for row in result.scalars().all()]


@router.post(
    "/admin/payment-qr",
    response_model=PaymentQrOut,
    status_code=status.HTTP_201_CREATED,
)
async def create_payment_qr(
    payload: PaymentQrCreateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PaymentQrOut:
    row = PaymentQrCode(
        method=payload.method,
        image_url=payload.image_url,
        note=payload.note,
        enabled=False,
    )
    db.add(row)
    await db.commit()
    await db.refresh(row)
    return _out(row)


@router.patch("/admin/payment-qr/{qr_id}", response_model=PaymentQrOut)
async def update_payment_qr(
    qr_id: int,
    payload: PaymentQrUpdateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> PaymentQrOut:
    row = await db.get(PaymentQrCode, qr_id)
    if row is None:
        raise HTTPException(status_code=404, detail="收款码不存在")
    if payload.image_url is not None:
        row.image_url = payload.image_url
    if payload.note is not None:
        row.note = payload.note
    if payload.enabled is not None:
        if payload.enabled:
            # 同一收款方式只允许启用一个，启用当前项时停用同类的其它项。
            await db.execute(
                update(PaymentQrCode)
                .where(
                    PaymentQrCode.method == row.method,
                    PaymentQrCode.id != row.id,
                    PaymentQrCode.enabled.is_(True),
                )
                .values(enabled=False, updated_at=_now())
            )
            row.enabled = True
        else:
            row.enabled = False
    row.updated_at = _now()
    await db.commit()
    await db.refresh(row)
    return _out(row)


@router.delete("/admin/payment-qr/{qr_id}")
async def delete_payment_qr(
    qr_id: int,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> dict:
    row = await db.get(PaymentQrCode, qr_id)
    if row is None:
        raise HTTPException(status_code=404, detail="收款码不存在")
    await db.delete(row)
    await db.commit()
    return {"ok": True}