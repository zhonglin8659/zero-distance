from __future__ import annotations

from app.contact_filter import describe_block, detect_contacts


def expect_hit(text: str, categories: list[str]) -> None:
    got = detect_contacts(text)
    for category in categories:
        assert category in got, f"{text!r} 期望命中 {category}，实际 {got}"


def expect_clean(text: str | None) -> None:
    got = detect_contacts(text)
    assert got == [], f"{text!r} 期望不命中，实际 {got}"


def main() -> None:
    # 手机号（含分隔、+86、全角、中文数字）
    for text in [
        "13800138000",
        "我的手机号是 138-0013-8000",
        "电话 138 0013 8000",
        "+8613800138000",
        "手机号：１３８００１３８０００",
        "幺三八零零一三八零零零",
    ]:
        expect_hit(text, ["phone"])

    # 微信号
    for text in [
        "wxid_abc123xyz",
        "加我微信 abc12345",
        "微信：John_Doe88",
        "vx：zhangsan2024",
    ]:
        expect_hit(text, ["wechat"])

    # QQ 号
    for text in ["QQ 123456789", "加我扣扣：88888888", "qq号:1234567"]:
        expect_hit(text, ["qq"])

    # 其他平台账号
    for text in ["抖音号 abc123", "小红书账号 xiaohong", "telegram id 999"]:
        expect_hit(text, ["other_platform"])

    # 纯联系方式意图短语
    for text in ["加我微信吧", "留个联系方式", "打我电话"]:
        expect_hit(text, ["contact"])

    # 不应误伤
    for text in [
        "",
        None,
        "我们聊聊项目细节吧",
        "微信支付怎么用",
        "一共 12345678 元",
        "订单号 123456789012345",
        "明早 9 点见面",
        "我的年龄 23 岁",
    ]:
        expect_clean(text)

    assert "手机号" in describe_block(["phone"])
    assert "微信号" in describe_block(["wechat"])
    assert describe_block([])  # 不应为空

    print("PASS: contact_filter unit tests")


if __name__ == "__main__":
    main()