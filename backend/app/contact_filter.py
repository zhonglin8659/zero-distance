from __future__ import annotations

"""识别普通用户与平台用户聊天中的站外联系方式。

服务端权威校验：只在“普通用户 ↔ 平台用户”的会话里生效，
命中手机号、微信号、QQ 号等联系方式时由调用方直接拒绝发送。
纯文本规则无法做到 100% 覆盖（拆分发送、图片截图、谐音等仍可绕过），
这里的定位是拦截常见直白形式并给出明确提示。
"""

import re
import unicodedata


# 类别 -> 中文标签（用于拼装拒绝提示）
CATEGORY_LABELS: dict[str, str] = {
    "phone": "手机号",
    "wechat": "微信号",
    "qq": "QQ号",
    "other_platform": "其他平台账号",
    "contact": "联系方式",
}

# 需要清除的零宽/方向控制字符（常用于规避检测）
_ZERO_WIDTH_CHARS = dict.fromkeys(
    map(ord, "\u200b\u200c\u200d\u200e\u200f\u2060\ufeff"), None
)

# 逐字读法常见的中文数字/别名 -> 阿拉伯数字（电话、账号常被逐字念出）
_CN_DIGIT_MAP = {
    "零": "0", "〇": "0", "洞": "0",
    "一": "1", "幺": "1", "壹": "1",
    "二": "2", "两": "2", "贰": "2",
    "三": "3", "叁": "3",
    "四": "4", "肆": "4",
    "五": "5", "伍": "5",
    "六": "6", "陆": "6",
    "七": "7", "柒": "7",
    "八": "8", "捌": "8",
    "九": "9", "玖": "9",
}
_CN_TRANSLATE = str.maketrans(_CN_DIGIT_MAP)

# 手机号：1[3-9] 开头 11 位，允许数字之间带少量分隔符，可选 +86 前缀
_PHONE_RE = re.compile(
    r"(?<!\d)(?:\+?86[\s\-]?)?1[3-9](?:[\s\-\.·•_*]{0,2}\d){9}(?!\d)"
)

# 固定电话：区号 0 开头 + 7~8 位号码
_LANDLINE_RE = re.compile(r"(?<!\d)0\d{2,3}[\s\-]?\d{7,8}(?!\d)")

# 微信号：wxid_ 原始 ID
_WXID_RE = re.compile(r"wxid_[a-z0-9_\-]{3,}")

# 微信号：关键词 + 账号（微信号规则：字母开头，6~20 位字母/数字/下划线/减号）
_WECHAT_ID_RE = re.compile(
    r"(?:wx|vx|v信|微信|威信|薇信|薇心|唯信|weixin|wechat|加v|加微)"
    r"\s*(?:号|id)?\s*[:：=\-]?\s*([a-z][a-z0-9_\-]{5,19})"
)

# QQ 号：关键词 + 5~12 位数字
_QQ_RE = re.compile(
    r"(?:qq|扣扣|企鹅|q号)\s*(?:号|群)?\s*[:：=\-]?\s*(\d{5,12})"
)

# 其他常见平台账号：平台名 + “号/账号/id”
_OTHER_PLATFORM_RE = re.compile(
    r"(抖音|快手|微博|小红书|支付宝|钉钉|电报|telegram|whatsapp|instagram)"
    r"\s*(?:号|账号|id)"
)

# 明确的“交换联系方式”意图短语：普通用户与平台用户之间一律拒绝
_CONTACT_KEYWORDS: tuple[str, ...] = (
    "加微信", "加个微信", "加我微信", "加一下微信", "加下微信",
    "微信多少", "你微信", "你的微信", "微信号", "留个微信", "留微信",
    "加vx", "vx号", "wx号", "加个v", "加我v",
    "加qq", "加扣扣", "扣扣号", "qq号", "企鹅号", "qq群",
    "手机号", "手机号码", "电话号码", "留个电话", "留下电话",
    "打我电话", "电话多少", "你电话", "你的电话",
    "联系方式", "留个联系方式", "扫码加我", "加我好友",
)


def normalize_text(text: str) -> str:
    """归一化：全角转半角、去零宽字符、中文数字转阿拉伯数字、转小写。"""
    folded = unicodedata.normalize("NFKC", text)
    folded = folded.translate(_ZERO_WIDTH_CHARS)
    folded = folded.translate(_CN_TRANSLATE)
    return folded.lower()


def detect_contacts(text: str | None) -> list[str]:
    """返回命中的联系方式类别列表（按固定顺序去重）；未命中返回空列表。"""
    if not text:
        return []
    normalized = normalize_text(text)
    found: list[str] = []

    if _PHONE_RE.search(normalized) or _LANDLINE_RE.search(normalized):
        found.append("phone")
    if _WXID_RE.search(normalized) or _WECHAT_ID_RE.search(normalized):
        found.append("wechat")
    if _QQ_RE.search(normalized):
        found.append("qq")
    if _OTHER_PLATFORM_RE.search(normalized):
        found.append("other_platform")
    if any(keyword in normalized for keyword in _CONTACT_KEYWORDS):
        if "contact" not in found:
            found.append("contact")

    return found


def describe_block(categories: list[str]) -> str:
    """根据命中类别生成面向用户的明确提示。"""
    specific = [c for c in categories if c != "contact"]
    effective = specific or categories
    labels: list[str] = []
    for category in effective:
        label = CATEGORY_LABELS.get(category, "联系方式")
        if label not in labels:
            labels.append(label)
    joined = "、".join(labels) if labels else "联系方式"
    return f"消息中不能包含{joined}，普通用户与平台用户之间请使用平台内沟通，禁止交换站外联系方式。"