from __future__ import annotations

from datetime import datetime, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.deps import get_current_user, require_admin
from app.models import Conversation, PaymentQrCode, Transaction, User
from app.realtime import manager
from app.schemas import (
    TransactionAcceptRequest,
    TransactionCreateRequest,
    TransactionOut,
    TransactionSummaryOut,
)
from app.serializers import transaction_to_out
from app.services import (
    broadcast_message_new,
    create_message,
    get_conversation_members,
    is_member,
)


router = APIRouter(tags=["transactions"])

METHOD_LABELS = {"wechat": "微信", "alipay": "支付宝", "other": "其他"}
ACTIVE_STATUSES = ("pending", "accepted")


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _fmt_amount(cents: int) -> str:
    return f"{cents // 100}.{cents % 100:02d}"


async def _tx_out(db: AsyncSession, tx: Transaction) -> TransactionOut:
    initiator = await db.get(User, tx.initiator_id) if tx.initiator_id else None
    payer = await db.get(User, tx.payer_id) if tx.payer_id else None
    return transaction_to_out(tx, initiator, payer)


async def _broadcast(tx: Transaction, out: TransactionOut, event_type: str) -> None:
    payload = {"type": event_type, "transaction": out.model_dump(mode="json")}
    await manager.broadcast([tx.initiator_id, tx.payer_id], payload)


async def _system_message(db: AsyncSession, tx: Transaction, content: str) -> None:
    conversation = await db.get(Conversation, tx.conversation_id)
    if conversation is None:
        return
    message, _created = await create_message(
        db,
        conversation,
        None,
        "system",
        content=content,
        public_id="system",
        sender_name="系统",
    )
    await broadcast_message_new(db, message)


@router.post(
    "/transactions",
    response_model=TransactionOut,
    status_code=status.HTTP_201_CREATED,
)
async def create_transaction(
    payload: TransactionCreateRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionOut:
    if user.role != "platform":
        raise HTTPException(status_code=403, detail="仅平台用户可以发起交易")
    conversation = await db.get(Conversation, payload.conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="会话不存在")
    if conversation.conv_type != "dm":
        raise HTTPException(status_code=400, detail="仅在私聊中可以发起交易")
    if not await is_member(db, conversation.id, user.id):
        raise HTTPException(status_code=403, detail="你不在该会话中")

    members = await get_conversation_members(db, conversation.id)
    payer = next(
        (m for m in members if m.id != user.id and not m.is_shadow),
        None,
    )
    if payer is None:
        raise HTTPException(status_code=400, detail="找不到交易对象")
    if payer.role != "normal":
        raise HTTPException(status_code=400, detail="只能向普通用户发起交易")

    existing = await db.execute(
        select(Transaction).where(
            Transaction.conversation_id == conversation.id,
            Transaction.status.in_(ACTIVE_STATUSES),
        )
    )
    if existing.scalars().first() is not None:
        raise HTTPException(
            status_code=400, detail="当前有一笔交易正在进行中，请先完成或等待对方处理"
        )

    tx = Transaction(
        conversation_id=conversation.id,
        initiator_id=user.id,
        payer_id=payer.id,
        amount_cents=payload.amount_cents,
        status="pending",
    )
    db.add(tx)
    await db.commit()
    await db.refresh(tx)

    await _system_message(
        db,
        tx,
        f"【交易】发起一笔交易 ¥{_fmt_amount(tx.amount_cents)}，等待对方确认",
    )
    out = await _tx_out(db, tx)
    await _broadcast(tx, out, "transaction.new")
    return out


@router.get("/transactions/pending", response_model=list[TransactionOut])
async def pending_transactions(
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> list[TransactionOut]:
    """当前用户作为收款方、尚未完成的交易（待确认 + 已接受待支付）。"""
    result = await db.execute(
        select(Transaction)
        .where(
            Transaction.payer_id == user.id,
            Transaction.status.in_(ACTIVE_STATUSES),
        )
        .order_by(Transaction.id.asc())
    )
    rows = list(result.scalars().all())
    return [await _tx_out(db, tx) for tx in rows]


@router.get("/transactions/{transaction_id}", response_model=TransactionOut)
async def get_transaction(
    transaction_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionOut:
    tx = await db.get(Transaction, transaction_id)
    if tx is None:
        raise HTTPException(status_code=404, detail="交易不存在")
    if user.id not in (tx.initiator_id, tx.payer_id):
        raise HTTPException(status_code=403, detail="无权查看该交易")
    return await _tx_out(db, tx)


@router.post("/transactions/{transaction_id}/reject", response_model=TransactionOut)
async def reject_transaction(
    transaction_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionOut:
    tx = await db.get(Transaction, transaction_id)
    if tx is None:
        raise HTTPException(status_code=404, detail="交易不存在")
    if user.id != tx.payer_id:
        raise HTTPException(status_code=403, detail="只有收款方可以操作该交易")
    if tx.status != "pending":
        raise HTTPException(status_code=400, detail="当前交易状态不可驳回")

    tx.status = "rejected"
    tx.rejected_at = _now()
    tx.updated_at = _now()
    await db.commit()
    await db.refresh(tx)

    await _system_message(db, tx, "【交易】对方已拒绝本次交易")
    out = await _tx_out(db, tx)
    await _broadcast(tx, out, "transaction.updated")
    return out


@router.post("/transactions/{transaction_id}/accept", response_model=TransactionOut)
async def accept_transaction(
    transaction_id: int,
    payload: TransactionAcceptRequest,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionOut:
    tx = await db.get(Transaction, transaction_id)
    if tx is None:
        raise HTTPException(status_code=404, detail="交易不存在")
    if user.id != tx.payer_id:
        raise HTTPException(status_code=403, detail="只有收款方可以操作该交易")
    if tx.status != "pending":
        raise HTTPException(status_code=400, detail="当前交易状态不可接受")

    qr_result = await db.execute(
        select(PaymentQrCode)
        .where(
            PaymentQrCode.method == payload.payment_method,
            PaymentQrCode.enabled.is_(True),
        )
        .order_by(PaymentQrCode.id.desc())
        .limit(1)
    )
    qr = qr_result.scalar_one_or_none()
    if qr is None:
        raise HTTPException(
            status_code=400, detail="该收款方式暂未配置收款码，请选择其他方式"
        )

    tx.status = "accepted"
    tx.payment_method = payload.payment_method
    tx.qr_image_url = qr.image_url
    tx.qr_note = qr.note
    tx.accepted_at = _now()
    tx.updated_at = _now()
    await db.commit()
    await db.refresh(tx)

    label = METHOD_LABELS.get(payload.payment_method, "收款")
    await _system_message(db, tx, f"【交易】对方已接受，收款方式：{label}")
    out = await _tx_out(db, tx)
    await _broadcast(tx, out, "transaction.updated")
    return out


@router.post("/transactions/{transaction_id}/paid", response_model=TransactionOut)
async def paid_transaction(
    transaction_id: int,
    user: Annotated[User, Depends(get_current_user)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionOut:
    tx = await db.get(Transaction, transaction_id)
    if tx is None:
        raise HTTPException(status_code=404, detail="交易不存在")
    if user.id != tx.payer_id:
        raise HTTPException(status_code=403, detail="只有收款方可以操作该交易")
    if tx.status != "accepted":
        raise HTTPException(status_code=400, detail="当前交易状态不可确认支付")

    tx.status = "paid"
    tx.paid_at = _now()
    tx.updated_at = _now()
    await db.commit()
    await db.refresh(tx)

    await _system_message(db, tx, "【交易】已确认支付完成")
    out = await _tx_out(db, tx)
    await _broadcast(tx, out, "transaction.updated")
    return out


@router.get("/admin/transactions", response_model=list[TransactionOut])
async def admin_transactions(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
    tx_status: str | None = Query(
        default=None, alias="status", pattern="^(pending|accepted|paid|rejected)$"
    ),
    q: str | None = Query(default=None, max_length=64),
    limit: int = Query(default=100, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
) -> list[TransactionOut]:
    stmt = select(Transaction)
    if tx_status:
        stmt = stmt.where(Transaction.status == tx_status)
    if q and q.strip():
        pattern = f"%{q.strip()}%"
        uid_result = await db.execute(
            select(User.id).where(User.nickname.ilike(pattern))
        )
        uids = [row[0] for row in uid_result.all()]
        if not uids:
            return []
        stmt = stmt.where(
            or_(
                Transaction.initiator_id.in_(uids),
                Transaction.payer_id.in_(uids),
            )
        )
    stmt = stmt.order_by(Transaction.id.desc()).limit(limit).offset(offset)
    rows = list((await db.execute(stmt)).scalars().all())
    user_ids: set[int] = set()
    for tx in rows:
        if tx.initiator_id:
            user_ids.add(tx.initiator_id)
        if tx.payer_id:
            user_ids.add(tx.payer_id)
    users: dict[int, User] = {}
    if user_ids:
        user_result = await db.execute(select(User).where(User.id.in_(user_ids)))
        users = {u.id: u for u in user_result.scalars().all()}
    return [
        transaction_to_out(tx, users.get(tx.initiator_id), users.get(tx.payer_id))
        for tx in rows
    ]


@router.get("/admin/transactions/summary", response_model=TransactionSummaryOut)
async def admin_transactions_summary(
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[AsyncSession, Depends(get_db)],
) -> TransactionSummaryOut:
    result = await db.execute(
        select(
            Transaction.status,
            func.count(),
            func.coalesce(func.sum(Transaction.amount_cents), 0),
        ).group_by(Transaction.status)
    )
    summary = TransactionSummaryOut()
    for tx_status, count, total in result.all():
        count = int(count or 0)
        total = int(total or 0)
        summary.total_count += count
        if tx_status == "paid":
            summary.paid_count = count
            summary.paid_total_cents = total
        elif tx_status == "accepted":
            summary.accepted_count = count
        elif tx_status == "pending":
            summary.pending_count = count
        elif tx_status == "rejected":
            summary.rejected_count = count
    return summary