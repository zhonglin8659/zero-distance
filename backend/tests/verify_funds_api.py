from __future__ import annotations

import os
import uuid

import httpx


BASE_URL = os.getenv("BASE_URL", "http://127.0.0.1:8010")
ADMIN_USERNAME = os.getenv("ADMIN_USERNAME", "admin")
ADMIN_PASSWORD = os.getenv("ADMIN_PASSWORD", "admin")


def auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def make_device(tag: str) -> dict:
    suffix = uuid.uuid4().hex
    return {
        "device": {
            "android_id": f"fund-{tag}-{suffix}",
            "manufacturer": "Test",
            "model": "Pixel",
            "brand": "Google",
            "fingerprint": f"fund-{suffix}",
            "app_version": "0.1.0",
        }
    }


def register(client: httpx.Client, device: dict) -> dict:
    r = client.post(f"{BASE_URL}/api/v1/auth/device", json=device)
    r.raise_for_status()
    return r.json()


def expect(response: httpx.Response, code: int) -> httpx.Response:
    if response.status_code != code:
        raise AssertionError(f"期望 {code}，实际 {response.status_code}: {response.text}")
    return response


def main() -> None:
    with httpx.Client(timeout=20.0) as client:
        expect(client.get(f"{BASE_URL}/health"), 200)
        expect(client.get(f"{BASE_URL}/health/db"), 200)

        admin = expect(
            client.post(
                f"{BASE_URL}/api/v1/auth/admin/login",
                json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD},
            ),
            200,
        ).json()
        ah = auth(admin["access_token"])

        dev_p, dev_n = make_device("p"), make_device("n")
        normal = register(client, dev_n)
        platform = register(client, dev_p)
        tn, tp = normal["access_token"], platform["access_token"]
        un, up = normal["user"], platform["user"]

        # 普通用户 N 提升为... 不；平台用户 P 提升为 platform
        expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{up['id']}/role",
                json={"role": "platform"},
                headers=ah,
            ),
            200,
        )
        platform = register(client, dev_p)
        tp = platform["access_token"]
        assert platform["user"]["role"] == "platform"

        # ---- 收款码管理：新增两个微信码，启用互斥 ----
        qr1 = expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/payment-qr",
                json={"method": "wechat", "image_url": "/uploads/test/wx1.jpg", "note": "微信一"},
                headers=ah,
            ),
            201,
        ).json()
        assert qr1["enabled"] is False
        qr2 = expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/payment-qr",
                json={"method": "wechat", "image_url": "/uploads/test/wx2.jpg", "note": "微信二"},
                headers=ah,
            ),
            201,
        ).json()
        expect(
            client.patch(
                f"{BASE_URL}/api/v1/admin/payment-qr/{qr1['id']}",
                json={"enabled": True}, headers=ah,
            ),
            200,
        )
        second = expect(
            client.patch(
                f"{BASE_URL}/api/v1/admin/payment-qr/{qr2['id']}",
                json={"enabled": True}, headers=ah,
            ),
            200,
        ).json()
        assert second["enabled"] is True
        listed = expect(
            client.get(f"{BASE_URL}/api/v1/admin/payment-qr", params={"method": "wechat"}, headers=ah),
            200,
        ).json()
        enabled_rows = [r for r in listed if r["enabled"]]
        assert len(enabled_rows) == 1 and enabled_rows[0]["id"] == qr2["id"], enabled_rows

        # 支付宝收款码
        alipay = expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/payment-qr",
                json={"method": "alipay", "image_url": "/uploads/test/ali.jpg", "note": "支付宝"},
                headers=ah,
            ),
            201,
        ).json()
        expect(
            client.patch(
                f"{BASE_URL}/api/v1/admin/payment-qr/{alipay['id']}",
                json={"enabled": True}, headers=ah,
            ),
            200,
        )

        # ---- 普通用户 N 发起与平台用户 P 的私聊 ----
        dm = expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/dm",
                json={"target_user_id": up["id"]},
                headers=auth(tn),
            ),
            201,
        ).json()
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                json={"type": "text", "content": "你好，想咨询价格", "client_msg_id": uuid.uuid4().hex},
                headers=auth(tn),
            ),
            201,
        )

        # 普通用户不能发起交易
        expect(
            client.post(
                f"{BASE_URL}/api/v1/transactions",
                json={"conversation_id": dm["id"], "amount_cents": 5000},
                headers=auth(tn),
            ),
            403,
        )

        # 平台用户发起交易 123.45
        tx = expect(
            client.post(
                f"{BASE_URL}/api/v1/transactions",
                json={"conversation_id": dm["id"], "amount_cents": 12345},
                headers=auth(tp),
            ),
            201,
        ).json()
        assert tx["status"] == "pending" and tx["amount_cents"] == 12345
        tx_id = tx["id"]

        # 重复发起会被拒绝（已有进行中交易）
        expect(
            client.post(
                f"{BASE_URL}/api/v1/transactions",
                json={"conversation_id": dm["id"], "amount_cents": 100},
                headers=auth(tp),
            ),
            400,
        )

        # 收款方 N 能看到待处理
        pending = expect(
            client.get(f"{BASE_URL}/api/v1/transactions/pending", headers=auth(tn)),
            200,
        ).json()
        assert any(p["id"] == tx_id for p in pending)

        # N 驳回
        rejected = expect(
            client.post(f"{BASE_URL}/api/v1/transactions/{tx_id}/reject", headers=auth(tn)),
            200,
        ).json()
        assert rejected["status"] == "rejected"

        # 平台用户可重新发起
        tx2 = expect(
            client.post(
                f"{BASE_URL}/api/v1/transactions",
                json={"conversation_id": dm["id"], "amount_cents": 8800},
                headers=auth(tp),
            ),
            201,
        ).json()
        tx2_id = tx2["id"]

        # N 接受（微信）
        accepted = expect(
            client.post(
                f"{BASE_URL}/api/v1/transactions/{tx2_id}/accept",
                json={"payment_method": "wechat"},
                headers=auth(tn),
            ),
            200,
        ).json()
        assert accepted["status"] == "accepted"
        assert accepted["qr_image_url"] == "/uploads/test/wx2.jpg", accepted
        assert accepted["payment_method"] == "wechat"

        # N 确认已支付
        paid = expect(
            client.post(f"{BASE_URL}/api/v1/transactions/{tx2_id}/paid", headers=auth(tn)),
            200,
        ).json()
        assert paid["status"] == "paid"

        # 管理员列表 & 汇总
        all_tx = expect(
            client.get(f"{BASE_URL}/api/v1/admin/transactions", headers=ah),
            200,
        ).json()
        assert len(all_tx) >= 2
        ids = {t["id"]: t for t in all_tx}
        assert ids[tx_id]["status"] == "rejected"
        assert ids[tx2_id]["status"] == "paid"

        summary = expect(
            client.get(f"{BASE_URL}/api/v1/admin/transactions/summary", headers=ah),
            200,
        ).json()
        assert summary["paid_count"] >= 1
        assert summary["paid_total_cents"] >= 8800

        # 收款码删除
        expect(
            client.delete(f"{BASE_URL}/api/v1/admin/payment-qr/{qr1['id']}", headers=ah),
            200,
        )

        # 聊天内出现交易系统消息
        msgs = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                headers=auth(tn),
            ),
            200,
        ).json()
        assert any("交易" in (m.get("content") or "") for m in msgs), "应有交易系统消息"

        print("PASS: funds / transactions API integration tests")


if __name__ == "__main__":
    main()