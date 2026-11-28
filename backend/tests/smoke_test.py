from __future__ import annotations

import io
import os
import uuid

import httpx
from PIL import Image


BASE_URL = os.getenv("BASE_URL", "http://127.0.0.1:8010")
ADMIN_USERNAME = os.getenv("ADMIN_USERNAME", "admin")
ADMIN_PASSWORD = os.getenv("ADMIN_PASSWORD", "Zd_Admin_2026!")


def auth_header(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def make_device(tag: str) -> dict:
    suffix = uuid.uuid4().hex
    return {
        "device": {
            "android_id": f"test-{tag}-{suffix}",
            "manufacturer": "Test",
            "model": "Pixel",
            "brand": "Google",
            "fingerprint": f"test-fingerprint-{suffix}",
            "app_version": "0.1.0",
        }
    }


def register(client: httpx.Client, device: dict) -> dict:
    response = client.post(f"{BASE_URL}/api/v1/auth/device", json=device)
    response.raise_for_status()
    return response.json()


def expect(response: httpx.Response, code: int) -> httpx.Response:
    if response.status_code != code:
        raise AssertionError(
            f"expected {code}, got {response.status_code}: {response.text}"
        )
    return response


def main() -> None:
    with httpx.Client(timeout=20.0) as client:
        expect(client.get(f"{BASE_URL}/health"), 200)
        expect(client.get(f"{BASE_URL}/health/db"), 200)

        login = expect(
            client.post(
                f"{BASE_URL}/api/v1/auth/admin/login",
                json={"username": ADMIN_USERNAME, "password": ADMIN_PASSWORD},
            ),
            200,
        ).json()
        admin_token = login["access_token"]
        admin_headers = auth_header(admin_token)

        device_a = make_device("a")
        device_b = make_device("b")
        device_c = make_device("c")
        a = register(client, device_a)
        b = register(client, device_b)
        c = register(client, device_c)
        token_a = a["access_token"]
        token_b = b["access_token"]
        token_c = c["access_token"]
        user_a = a["user"]
        user_b = b["user"]
        user_c = c["user"]
        assert user_a["role"] == "normal"

        conversations = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations", headers=auth_header(token_a)
            ),
            200,
        ).json()
        assert isinstance(conversations, list)

        # 普通用户不能建群、不能拉人
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/group",
                json={"title": "测试群", "member_ids": [user_b["id"]]},
                headers=auth_header(token_a),
            ),
            403,
        )
        # 普通用户之间可以私聊
        dm = expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/dm",
                json={"target_user_id": user_b["id"]},
                headers=auth_header(token_a),
            ),
            201,
        ).json()
        # 普通用户不能往已有会话里拉人
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/members",
                json={"user_ids": [user_c["id"]]},
                headers=auth_header(token_a),
            ),
            403,
        )
        message = expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                json={
                    "type": "text",
                    "content": "hello from A",
                    "client_msg_id": uuid.uuid4().hex,
                },
                headers=auth_header(token_a),
            ),
            201,
        ).json()

        messages_b = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                headers=auth_header(token_b),
            ),
            200,
        ).json()
        assert any(item["id"] == message["id"] for item in messages_b)

        # 平台用户不能主动发起，也不能搜索用户
        expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{user_b['id']}/role",
                json={"role": "platform"},
                headers=admin_headers,
            ),
            200,
        )
        b = register(client, device_b)
        token_b = b["access_token"]
        assert b["user"]["role"] == "platform"
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/dm",
                json={"target_user_id": user_a["id"]},
                headers=auth_header(token_b),
            ),
            403,
        )
        expect(
            client.get(
                f"{BASE_URL}/api/v1/users/directory", headers=auth_header(token_b)
            ),
            403,
        )

        # 普通用户发起后，平台用户可以回复
        dm_again = expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/dm",
                json={"target_user_id": user_b["id"]},
                headers=auth_header(token_a),
            ),
            201,
        ).json()
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm_again['id']}/messages",
                json={"type": "text", "content": "reply from B"},
                headers=auth_header(token_b),
            ),
            201,
        )

        # 新转平台用户在没有普通用户先联系前不能发消息
        expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{user_c['id']}/role",
                json={"role": "platform"},
                headers=admin_headers,
            ),
            200,
        )
        c = register(client, device_c)
        token_c = c["access_token"]
        dm_c = expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/dm",
                json={"target_user_id": user_c["id"]},
                headers=auth_header(token_a),
            ),
            201,
        ).json()
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm_c['id']}/messages",
                json={"type": "text", "content": "C should not initiate"},
                headers=auth_header(token_c),
            ),
            403,
        )

        # 管理员建群、加人
        group = expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/groups",
                json={"title": "管理员创建的群", "member_ids": [user_a["id"]]},
                headers=admin_headers,
            ),
            201,
        ).json()
        group_conversations = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations", headers=auth_header(token_a)
            ),
            200,
        ).json()
        assert any(item["id"] == group["id"] for item in group_conversations)

        # 管理员以“平台客服”身份给普通用户发消息
        admin_message = expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{user_a['id']}/message",
                json={"type": "text", "content": "平台通知：请查收"},
                headers=admin_headers,
            ),
            201,
        ).json()
        assert admin_message["sender_public_id"] == "platform_service"
        support_messages = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations/{admin_message['conversation_id']}/messages",
                headers=auth_header(token_a),
            ),
            200,
        ).json()
        support = [m for m in support_messages if m["id"] == admin_message["id"]]
        assert support and support[0]["sender_name"] == "平台客服"
        assert support[0]["sender_id"] is None

        # 管理员可查看普通用户的会话和全部消息
        user_conversations = expect(
            client.get(
                f"{BASE_URL}/api/v1/admin/users/{user_a['id']}/conversations",
                headers=admin_headers,
            ),
            200,
        ).json()
        assert any(item["id"] == dm["id"] for item in user_conversations)
        all_messages = expect(
            client.get(
                f"{BASE_URL}/api/v1/admin/messages",
                params={"q": "hello from A"},
                headers=admin_headers,
            ),
            200,
        ).json()
        assert all_messages

        # 管理员删除消息，普通用户侧看到墓碑
        expect(
            client.delete(
                f"{BASE_URL}/api/v1/admin/messages/{message['id']}",
                headers=admin_headers,
            ),
            200,
        )
        after_delete = expect(
            client.get(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                headers=auth_header(token_a),
            ),
            200,
        ).json()
        deleted = [m for m in after_delete if m["id"] == message["id"]][0]
        assert deleted["deleted"] is True
        assert deleted["content"] is None

        # 图片上传和图片消息
        image = Image.new("RGB", (32, 32), (255, 0, 0))
        buffer = io.BytesIO()
        image.save(buffer, format="PNG")
        upload = expect(
            client.post(
                f"{BASE_URL}/api/v1/uploads/image",
                headers=auth_header(token_a),
                files={"file": ("test.png", buffer.getvalue(), "image/png")},
            ),
            200,
        ).json()
        assert upload["url"].startswith("/uploads/")
        assert upload["thumb_url"].startswith("/uploads/")
        expect(
            client.get(f"{BASE_URL}{upload['thumb_url']}", headers=auth_header(token_a)),
            200,
        )
        expect(
            client.post(
                f"{BASE_URL}/api/v1/conversations/{dm['id']}/messages",
                json={
                    "type": "image",
                    "image_url": upload["url"],
                    "thumb_url": upload["thumb_url"],
                    "client_msg_id": uuid.uuid4().hex,
                },
                headers=auth_header(token_a),
            ),
            201,
        )

        # 封禁后旧 token 失效，解封后可重新登录
        expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{user_a['id']}/ban",
                json={"reason": "测试封禁"},
                headers=admin_headers,
            ),
            200,
        )
        expect(
            client.get(f"{BASE_URL}/api/v1/users/me", headers=auth_header(token_a)),
            401,
        )
        expect(
            client.post(
                f"{BASE_URL}/api/v1/admin/users/{user_a['id']}/unban",
                headers=admin_headers,
            ),
            200,
        )
        a = register(client, device_a)
        token_a = a["access_token"]
        expect(
            client.get(f"{BASE_URL}/api/v1/users/me", headers=auth_header(token_a)),
            200,
        )

        logs = expect(
            client.get(
                f"{BASE_URL}/api/v1/admin/audit-logs", headers=admin_headers
            ),
            200,
        ).json()
        assert logs

        print("PASS: backend smoke test completed")


if __name__ == "__main__":
    main()