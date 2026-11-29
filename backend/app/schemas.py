from __future__ import annotations

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator


class DeviceInfo(BaseModel):
    android_id: str = Field(min_length=8, max_length=128)
    manufacturer: str = Field(default="", max_length=64)
    model: str = Field(default="", max_length=64)
    brand: str = Field(default="", max_length=64)
    fingerprint: str = Field(default="", max_length=255)
    app_version: str = Field(default="", max_length=32)


class DeviceAuthRequest(BaseModel):
    device: DeviceInfo


class AdminLoginRequest(BaseModel):
    username: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=128)


class UserOut(BaseModel):
    id: int
    nickname: str
    avatar_url: str | None = None
    role: str


class UserMeOut(UserOut):
    status: str
    username: str | None = None
    gender: str | None = None
    age: int | None = None
    height: int | None = None
    weight: int | None = None
    hobbies: str | None = None
    bio: str | None = None
    bio_images: list[str] | None = None
    created_at: datetime | None = None


class ProfileUpdateRequest(BaseModel):
    nickname: str | None = Field(default=None, min_length=1, max_length=64)
    avatar_url: str | None = Field(default=None, max_length=512)
    gender: str | None = Field(default=None, max_length=8)
    age: int | None = Field(default=None, ge=1, le=120)
    height: int | None = Field(default=None, ge=50, le=260)
    weight: int | None = Field(default=None, ge=20, le=300)
    hobbies: str | None = Field(default=None, max_length=255)
    bio: str | None = Field(default=None, max_length=2000)
    bio_images: list[str] | None = None

    @model_validator(mode="after")
    def validate_urls(self) -> "ProfileUpdateRequest":
        if self.avatar_url not in (None, "") and not self.avatar_url.startswith("/uploads/"):
            raise ValueError("头像地址无效")
        if self.bio_images:
            for url in self.bio_images:
                if not url.startswith("/uploads/"):
                    raise ValueError("简介图片地址无效")
        return self


class PasswordChangeRequest(BaseModel):
    old_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=6, max_length=128)

class PlatformCardOut(BaseModel):
    id: int
    nickname: str
    avatar_url: str | None = None
    gender: str | None = None
    age: int | None = None
    height: int | None = None
    weight: int | None = None
    hobbies: str | None = None
    bio: str | None = None
    bio_images: list[str] | None = None


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut


class AdminTokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut


class MessageOut(BaseModel):
    id: int
    conversation_id: int
    sender_id: int | None = None
    sender_name: str
    sender_avatar_url: str | None = None
    type: str
    content: str | None = None
    image_url: str | None = None
    thumb_url: str | None = None
    client_msg_id: str | None = None
    created_at: datetime
    deleted: bool = False


class DeletionOut(BaseModel):
    message_id: int
    conversation_id: int


class ConversationOut(BaseModel):
    id: int
    type: str
    title: str
    peer: UserOut | None = None
    member_count: int = 0
    unread_count: int = 0
    created_at: datetime
    last_message: MessageOut | None = None


class DMCreateRequest(BaseModel):
    target_user_id: int


class GroupCreateRequest(BaseModel):
    title: str = Field(min_length=1, max_length=128)
    member_ids: list[int] = Field(default_factory=list)


class MemberAddRequest(BaseModel):
    user_ids: list[int] = Field(min_length=1)


class ReadUpdateRequest(BaseModel):
    last_read_id: int = Field(ge=0)


class MessageCreateRequest(BaseModel):
    type: Literal["text", "image"]
    content: str | None = Field(default=None, max_length=4000)
    image_url: str | None = Field(default=None, max_length=512)
    thumb_url: str | None = Field(default=None, max_length=512)
    client_msg_id: str | None = Field(default=None, max_length=64)

    @model_validator(mode="after")
    def validate_payload(self) -> "MessageCreateRequest":
        if self.type == "text" and not (self.content and self.content.strip()):
            raise ValueError("文字消息内容不能为空")
        if self.type == "image" and not self.image_url:
            raise ValueError("图片消息必须提供 image_url")
        if self.image_url and not self.image_url.startswith("/uploads/"):
            raise ValueError("image_url 必须来自本服务上传接口")
        if self.thumb_url and not self.thumb_url.startswith("/uploads/"):
            raise ValueError("thumb_url 必须来自本服务上传接口")
        return self


class AdminMessageCreateRequest(BaseModel):
    type: Literal["text", "image"] = "text"
    content: str | None = Field(default=None, max_length=4000)
    image_url: str | None = Field(default=None, max_length=512)
    thumb_url: str | None = Field(default=None, max_length=512)

    @model_validator(mode="after")
    def validate_payload(self) -> "AdminMessageCreateRequest":
        if self.type == "text" and not (self.content and self.content.strip()):
            raise ValueError("文字消息内容不能为空")
        if self.type == "image" and not self.image_url:
            raise ValueError("图片消息必须提供 image_url")
        if self.image_url and not self.image_url.startswith("/uploads/"):
            raise ValueError("image_url 必须来自本服务上传接口")
        if self.thumb_url and not self.thumb_url.startswith("/uploads/"):
            raise ValueError("thumb_url 必须来自本服务上传接口")
        return self


class DeviceOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    manufacturer: str | None = None
    model: str | None = None
    brand: str | None = None
    app_version: str | None = None
    last_seen_at: datetime | None = None


class AdminUserOut(BaseModel):
    id: int
    nickname: str
    avatar_url: str | None = None
    role: str
    status: str
    review_status: str = "approved"
    is_shadow: bool
    device_key: str | None = None
    ban_reason: str | None = None
    created_at: datetime | None = None
    last_seen_at: datetime | None = None


class AdminUserDetailOut(AdminUserOut):
    devices: list[DeviceOut] = Field(default_factory=list)


class BanRequest(BaseModel):
    reason: str = Field(default="违反平台规定", max_length=255)


class RoleUpdateRequest(BaseModel):
    role: Literal["normal", "platform"]


class AdminMessageOut(BaseModel):
    id: int
    conversation_id: int
    sender_id: int | None = None
    sender_public_id: str
    sender_name: str
    sender_avatar_url: str | None = None
    type: str
    content: str | None = None
    image_url: str | None = None
    thumb_url: str | None = None
    client_msg_id: str | None = None
    created_at: datetime
    deleted: bool = False
    deleted_at: datetime | None = None
    deleted_by: int | None = None
    deleted_silent: bool = False


class ConversationParticipantOut(BaseModel):
    id: int
    nickname: str
    avatar_url: str | None = None
    role: str


class AdminConversationOverviewOut(BaseModel):
    id: int
    type: str
    title: str
    participants: list[ConversationParticipantOut]
    last_message: AdminMessageOut | None = None
    last_message_at: datetime | None = None
    created_at: datetime


class AdminLogOut(BaseModel):
    id: int
    admin_id: int
    action: str
    target_type: str | None = None
    target_id: str | None = None
    detail: dict | None = None
    created_at: datetime


class SyncResponse(BaseModel):
    messages: list[MessageOut]
    deletions: list[DeletionOut]
    last_id: int
    server_time: datetime
    has_more: bool = False


class UploadOut(BaseModel):
    url: str
    thumb_url: str | None = None
    width: int | None = None
    height: int | None = None

class RegisterRequest(BaseModel):
    device: DeviceInfo
    nickname: str = Field(min_length=1, max_length=64)
    username: str = Field(min_length=3, max_length=64)
    password: str = Field(min_length=6, max_length=128)
    role: Literal["normal", "platform"] = "normal"
    gender: str | None = Field(default=None, max_length=8)
    age: int | None = Field(default=None, ge=1, le=120)
    id_card_front_url: str | None = Field(default=None, max_length=512)
    id_card_back_url: str | None = Field(default=None, max_length=512)

    @model_validator(mode="after")
    def validate_platform(self) -> "RegisterRequest":
        if self.role == "platform":
            if self.gender not in ("male", "female"):
                raise ValueError("请选择性别")
            if self.age is None or self.age < 18 or self.age > 35:
                raise ValueError("年龄需在 18-35 岁之间")
            if not self.id_card_front_url or not self.id_card_back_url:
                raise ValueError("请上传身份证正反面照片")
            if not self.id_card_front_url.startswith("/uploads/") or not self.id_card_back_url.startswith("/uploads/"):
                raise ValueError("身份证照片地址无效")
        return self


class RegisterResponse(BaseModel):
    ok: bool = True
    role: str
    review_status: str
    message: str


class LoginRequest(BaseModel):
    device: DeviceInfo
    username: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=128)



class AnnouncementCreateRequest(BaseModel):
    audience: Literal["normal", "platform"]
    content: str = Field(min_length=1, max_length=500)


class AnnouncementUpdateRequest(BaseModel):
    content: str = Field(min_length=1, max_length=500)


class AnnouncementOut(BaseModel):
    id: int
    audience: str
    content: str
    status: str
    created_at: datetime
    published_at: datetime | None = None


class ServiceTerminateRequest(BaseModel):
    password: str = Field(min_length=1, max_length=128)


class PlatformServiceStatusOut(BaseModel):
    terminated: bool
    terminated_at: datetime | None = None


class PaymentQrOut(BaseModel):
    id: int
    method: str
    image_url: str
    note: str | None = None
    enabled: bool = False
    created_at: datetime


class PaymentQrCreateRequest(BaseModel):
    method: Literal["wechat", "alipay", "other"]
    image_url: str = Field(min_length=1, max_length=512)
    note: str | None = Field(default=None, max_length=255)

    @model_validator(mode="after")
    def validate_image(self) -> "PaymentQrCreateRequest":
        if not self.image_url.startswith("/uploads/"):
            raise ValueError("收款码图片地址无效")
        return self


class PaymentQrUpdateRequest(BaseModel):
    image_url: str | None = Field(default=None, max_length=512)
    note: str | None = Field(default=None, max_length=255)
    enabled: bool | None = None

    @model_validator(mode="after")
    def validate_image(self) -> "PaymentQrUpdateRequest":
        if self.image_url is not None and not self.image_url.startswith("/uploads/"):
            raise ValueError("收款码图片地址无效")
        return self


class TransactionOut(BaseModel):
    id: int
    conversation_id: int
    initiator_id: int
    initiator_nickname: str
    initiator_avatar_url: str | None = None
    payer_id: int
    payer_nickname: str
    payer_avatar_url: str | None = None
    amount_cents: int
    status: str
    payment_method: str | None = None
    qr_image_url: str | None = None
    qr_note: str | None = None
    created_at: datetime
    updated_at: datetime
    accepted_at: datetime | None = None
    paid_at: datetime | None = None
    rejected_at: datetime | None = None


class TransactionCreateRequest(BaseModel):
    conversation_id: int
    amount_cents: int = Field(ge=1, le=10_000_000)


class TransactionAcceptRequest(BaseModel):
    payment_method: Literal["wechat", "alipay", "other"]


class TransactionSummaryOut(BaseModel):
    total_count: int = 0
    paid_count: int = 0
    accepted_count: int = 0
    pending_count: int = 0
    rejected_count: int = 0
    paid_total_cents: int = 0
