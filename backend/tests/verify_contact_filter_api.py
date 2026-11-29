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
            "android_id": f"cf-{tag}-{suffix}",
            "manufacturer": "Test",
            "model": "Pixel",
            "brand": "Google",
            "fingerprint": f"cf-{suffix}",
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


def send(client, token, conv_id, content):
    return client.post(
        f"{BASE_URL}/api/v1/conversations/{conv_id}/messages",
        json={"type": "text", "content": content, "client_msg_id": uuid.uuid4().hex},
        headers=auth(token),
    )


def main() -> None:
    with httpx.Client(timeout=20.0) as client:
        expect(client.get(f"{BASE_URL}/health"), 200)
        expect(client.get(f"{BASE_URL}/health/db"), 200)

        admin_login = expect(
            client.post(
                f"{BASE_URL}/api/v1/auth/admin/login",
                json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD},
            ),
            200,
        ).json()
        admin_h = auth(admin_login["access_token"])

        dev_a, dev_b, dev_c = make_device("a"), make_device("b"), make_device("c")
        a = register(client, dev_a)
        b = register(client, dev_b)
        c = register(client, dev_c)
        ta, tb, tc = a["access_token"], b["access_token"], c["access_token"]
        ua, ub, uc = a["user"], b["user"], c["user"]

        # 把 B 提升为平台用户并重新登录拿新 token
        expect(
            client.post(f"{BASE_URL}/api/v1/admin/users/{ub['id']}/role",
                        json={"role": "platform"}, headers=admin_h),
            200,
        )
        b = register(client, dev_b)
        tb = b["access_token"]
        assert b["user"]["role"] == "platform"

        # ---- 普通 ↔ 平台 私聊：双向都应被拦截 ----
        dm = expect(
            client.post(f"{BASE_URL}/api/v1/conversations/dm",
                        json={"target_user_id": ub["id"]}, headers=auth(ta)),
            201,
        ).json()
        expect(send(client, ta, dm["id"], "你好，想咨询一下"), 201)

        r = send(client, ta, dm["id"], "手机号13800138000")
        expect(r, 400)
        assert "手机号" in r.json()["detail"], r.text

        r = send(client, ta, dm["id"], "加我微信 abc12345")
        expect(r, 400)
        assert "微信" in r.json()["detail"], r.text

        r = send(client, ta, dm["id"], "QQ 123456789")
        expect(r, 400)
        assert "QQ" in r.json()["detail"], r.text

        # 平台用户回发也应被拦截
        r = send(client, tb, dm["id"], "打我电话 13800138000")
        expect(r, 400)
        assert "手机号" in r.json()["detail"], r.text
        # 正常内容可回
        expect(send(client, tb, dm["id"], "好的，稍后回复你"), 201)

        # 被拦截的内容不应入库
        msgs = expect(
            client.get(f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                       headers=auth(ta)),
            200,
        ).json()
        texts = [m.get("content") or "" for m in msgs]
        assert not any("13800138000" in t for t in texts), "被拦截的手机号不应入库"
        assert any("你好，想咨询一下" == t for t in texts)

        # ---- 普通 ↔ 普通 私聊：不限制 ----
        dm_nn = expect(
            client.post(f"{BASE_URL}/api/v1/conversations/dm",
                        json={"target_user_id": uc["id"]}, headers=auth(ta)),
            201,
        ).json()
        expect(send(client, ta, dm_nn["id"], "我手机号13800138000 你记一下"), 201)

        # ---- 含普通+平台的群聊：也应拦截 ----
        g_mixed = expect(
            client.post(f"{BASE_URL}/api/v1/admin/groups",
                        json={"title": "混合群", "member_ids": [ua["id"], ub["id"]]},
                        headers=admin_h),
            201,
        ).json()
        r = send(client, ta, g_mixed["id"], "加微信 abc12345")
        expect(r, 400)
        r = send(client, tb, g_mixed["id"], "手机号13800138000")
        expect(r, 400)
        expect(send(client, ta, g_mixed["id"], "大家好，正常交流"), 201)

        # ---- 仅普通用户的群聊：不限制 ----
        g_normal = expect(
            client.post(f"{BASE_URL}/api/v1/admin/groups",
                        json={"title": "普通群", "member_ids": [ua["id"], uc["id"]]},
                        headers=admin_h),
            201,
        ).json()
        expect(send(client, ta, g_normal["id"], "手机号13800138000"), 201)

        # ---- 平台客服（管理员）通道不受限 ----
        expect(
            client.post(f"{BASE_URL}/api/v1/admin/users/{ua['id']}/message",
                        json={"type": "text", "content": "如需帮助请拨 13800138000"},
                        headers=admin_h),
            201,
        )

        print("PASS: contact filter API integration tests")


if __name__ == "__main__":
    main()