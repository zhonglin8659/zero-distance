from __future__ import annotations

import time

from fastapi import APIRouter, Query, WebSocket, WebSocketDisconnect

from app.database import SessionLocal
from app.deps import load_user_from_token
from app.realtime import manager


router = APIRouter(tags=["websocket"])


@router.websocket("/ws")
async def websocket_endpoint(
    websocket: WebSocket,
    token: str | None = Query(default=None),
) -> None:
    if not token:
        await websocket.close(code=4001, reason="missing token")
        return

    async with SessionLocal() as db:
        user = await load_user_from_token(token, db)
        if user is None:
            await websocket.close(code=4001, reason="invalid token")
            return

        await manager.connect(user.id, websocket)
        try:
            await manager.send_to_connection(
                user.id,
                websocket,
                {"type": "ready", "user_id": user.id, "role": user.role},
            )
            while True:
                payload = await websocket.receive_json()
                if payload.get("type") == "ping":
                    await manager.send_to_connection(
                        user.id,
                        websocket,
                        {"type": "pong", "ts": int(time.time())},
                    )
                else:
                    await manager.send_to_connection(
                        user.id,
                        websocket,
                        {
                            "type": "error",
                            "detail": "WebSocket 只用于接收事件；发送消息请调用 HTTP 接口",
                        },
                    )
        except WebSocketDisconnect:
            pass
        except Exception:
            pass
        finally:
            await manager.disconnect(user.id, websocket)