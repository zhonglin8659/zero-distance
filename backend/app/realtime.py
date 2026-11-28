from __future__ import annotations

import asyncio
import logging
from dataclasses import dataclass, field
from typing import Any

from fastapi import WebSocket

logger = logging.getLogger(__name__)

# 单个连接发送超时：慢客户端不能拖住整条广播链路。
SEND_TIMEOUT_SECONDS = 3.0
# 每个连接最多积压多少条事件；超出后主动断开，客户端重连后会重新拉取。
QUEUE_SIZE = 256


@dataclass(eq=False)
class _Connection:
    websocket: WebSocket
    queue: asyncio.Queue[dict[str, Any] | None] = field(
        default_factory=lambda: asyncio.Queue(maxsize=QUEUE_SIZE)
    )
    writer: asyncio.Task[None] | None = None
    closed: bool = False


class ConnectionManager:
    """In-process WebSocket registry with per-connection send queues.

    HTTP handlers only enqueue events; each connection has its own writer task
    with a send timeout, so one slow mobile client cannot block other users or
    the original HTTP request.
    """

    def __init__(self) -> None:
        self._connections: dict[int, set[_Connection]] = {}
        self._lock = asyncio.Lock()

    async def connect(self, user_id: int, websocket: WebSocket) -> None:
        await websocket.accept()
        conn = _Connection(websocket=websocket)
        async with self._lock:
            self._connections.setdefault(user_id, set()).add(conn)
        conn.writer = asyncio.create_task(self._writer(user_id, conn))

    async def _writer(self, user_id: int, conn: _Connection) -> None:
        try:
            while True:
                payload = await conn.queue.get()
                if payload is None:
                    break
                try:
                    await asyncio.wait_for(
                        conn.websocket.send_json(payload),
                        timeout=SEND_TIMEOUT_SECONDS,
                    )
                except asyncio.CancelledError:
                    raise
                except Exception:
                    # 连接已坏或发送超时，停止该连接的 writer。
                    break
        finally:
            conn.closed = True
            await self._remove(user_id, conn)
            try:
                await asyncio.wait_for(conn.websocket.close(code=1001), timeout=1.0)
            except Exception:
                pass

    async def _remove(self, user_id: int, conn: _Connection) -> None:
        async with self._lock:
            connections = self._connections.get(user_id)
            if not connections:
                return
            connections.discard(conn)
            if not connections:
                self._connections.pop(user_id, None)

    async def _find(self, user_id: int, websocket: WebSocket) -> _Connection | None:
        async with self._lock:
            for conn in self._connections.get(user_id, set()):
                if conn.websocket is websocket:
                    return conn
        return None

    async def disconnect(self, user_id: int, websocket: WebSocket) -> None:
        conn = await self._find(user_id, websocket)
        if conn is None:
            return
        conn.closed = True
        await self._remove(user_id, conn)
        try:
            conn.queue.put_nowait(None)
        except asyncio.QueueFull:
            pass
        if conn.writer is not None and conn.writer is not asyncio.current_task():
            conn.writer.cancel()

    @staticmethod
    def _drop_pending(conn: _Connection) -> None:
        while True:
            try:
                conn.queue.get_nowait()
            except asyncio.QueueEmpty:
                break

    async def _enqueue(self, conn: _Connection, payload: dict[str, Any]) -> None:
        if conn.closed:
            return
        try:
            conn.queue.put_nowait(payload)
        except asyncio.QueueFull:
            # 客户端长时间消费不过来，主动断开，避免拖慢其他用户。
            conn.closed = True
            if conn.writer is not None:
                conn.writer.cancel()

    async def send_to_connection(
        self, user_id: int, websocket: WebSocket, payload: dict[str, Any]
    ) -> None:
        conn = await self._find(user_id, websocket)
        if conn is not None:
            await self._enqueue(conn, payload)

    async def send_to_user(self, user_id: int, payload: dict[str, Any]) -> None:
        async with self._lock:
            connections = list(self._connections.get(user_id, set()))
        for conn in connections:
            await self._enqueue(conn, payload)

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
        for conn in connections:
            conn.closed = True
            self._drop_pending(conn)
            if event_type:
                try:
                    conn.queue.put_nowait({"type": event_type, "reason": reason})
                except asyncio.QueueFull:
                    pass
            try:
                conn.queue.put_nowait(None)
            except asyncio.QueueFull:
                pass
        for conn in connections:
            if conn.writer is None:
                continue
            try:
                await asyncio.wait_for(conn.writer, timeout=2.0)
            except asyncio.CancelledError:
                pass
            except Exception:
                conn.writer.cancel()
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
        for _, connections in targets:
            for conn in connections:
                conn.closed = True
                self._drop_pending(conn)
                if event_type:
                    try:
                        conn.queue.put_nowait({"type": event_type, "reason": reason})
                    except asyncio.QueueFull:
                        pass
                try:
                    conn.queue.put_nowait(None)
                except asyncio.QueueFull:
                    pass
        for user_id, connections in targets:
            for conn in connections:
                if conn.writer is None:
                    continue
                try:
                    await asyncio.wait_for(conn.writer, timeout=2.0)
                except asyncio.CancelledError:
                    pass
                except Exception:
                    conn.writer.cancel()
            if connections:
                logger.info("closed %s websocket(s) for user %s", len(connections), user_id)


manager = ConnectionManager()