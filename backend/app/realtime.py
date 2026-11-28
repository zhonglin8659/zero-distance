from __future__ import annotations

import asyncio
import logging
from typing import Any

from fastapi import WebSocket

logger = logging.getLogger(__name__)


class ConnectionManager:
    """In-process WebSocket registry.

    Run a single Uvicorn worker while using this manager. If the API is scaled
    to multiple workers later, replace the registry with Redis pub/sub.
    """

    def __init__(self) -> None:
        self._connections: dict[int, set[WebSocket]] = {}
        self._lock = asyncio.Lock()

    async def connect(self, user_id: int, websocket: WebSocket) -> None:
        await websocket.accept()
        async with self._lock:
            self._connections.setdefault(user_id, set()).add(websocket)

    async def disconnect(self, user_id: int, websocket: WebSocket) -> None:
        async with self._lock:
            connections = self._connections.get(user_id)
            if not connections:
                return
            connections.discard(websocket)
            if not connections:
                self._connections.pop(user_id, None)

    async def send_to_user(self, user_id: int, payload: dict[str, Any]) -> None:
        async with self._lock:
            connections = list(self._connections.get(user_id, set()))
        dead: list[WebSocket] = []
        for websocket in connections:
            try:
                await websocket.send_json(payload)
            except Exception:
                dead.append(websocket)
        for websocket in dead:
            await self.disconnect(user_id, websocket)

    async def broadcast(self, user_ids: set[int] | list[int], payload: dict[str, Any]) -> None:
        for user_id in set(user_ids):
            await self.send_to_user(user_id, payload)

    async def close_user(
        self,
        user_id: int,
        reason: str = "banned",
        event_type: str | None = "user.banned",
    ) -> None:
        async with self._lock:
            connections = list(self._connections.get(user_id, set()))
            self._connections.pop(user_id, None)
        for websocket in connections:
            if event_type:
                try:
                    await websocket.send_json({"type": event_type, "reason": reason})
                except Exception:
                    pass
            try:
                await websocket.close(code=4003, reason="closed")
            except Exception:
                pass
        if connections:
            logger.info("closed %s websocket(s) for user %s", len(connections), user_id)

    async def close_all_except(
        self,
        keep_user_ids: set[int] | list[int],
        reason: str = "service_terminated",
        event_type: str | None = "service.terminated",
    ) -> None:
        """关闭除指定用户外所有 WebSocket 连接（用于平台服务终止）。"""
        keep = set(keep_user_ids)
        async with self._lock:
            targets = [
                (user_id, list(conns))
                for user_id, conns in self._connections.items()
                if user_id not in keep
            ]
            for user_id, _ in targets:
                self._connections.pop(user_id, None)
        for user_id, connections in targets:
            for websocket in connections:
                if event_type:
                    try:
                        await websocket.send_json({"type": event_type, "reason": reason})
                    except Exception:
                        pass
                try:
                    await websocket.close(code=4003, reason="closed")
                except Exception:
                    pass
            if connections:
                logger.info("closed %s websocket(s) for user %s", len(connections), user_id)


manager = ConnectionManager()