package com.zerodistance.core.data

import com.google.gson.annotations.SerializedName

data class DeviceInfoPayload(
    val android_id: String,
    val manufacturer: String,
    val model: String,
    val brand: String,
    val fingerprint: String,
    val app_version: String,
)

data class DeviceAuthRequest(val device: DeviceInfoPayload)

data class User(
    val id: Long,
    val nickname: String,
    val avatar_url: String? = null,
    val role: String = "normal",
)

data class TokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String = "bearer",
    @SerializedName("expires_in") val expiresIn: Long = 0,
    val user: User,
)

data class Message(
    val id: Long,
    @SerializedName("conversation_id") val conversationId: Long,
    @SerializedName("sender_id") val senderId: Long? = null,
    @SerializedName("sender_name") val senderName: String = "",
    @SerializedName("sender_avatar_url") val senderAvatarUrl: String? = null,
    val type: String,
    val content: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("thumb_url") val thumbUrl: String? = null,
    @SerializedName("client_msg_id") val clientMsgId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val deleted: Boolean = false,
)

data class Conversation(
    val id: Long,
    val type: String,
    val title: String,
    val peer: User? = null,
    @SerializedName("member_count") val memberCount: Int = 0,
    @SerializedName("unread_count") val unreadCount: Int = 0,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("last_message") val lastMessage: Message? = null,
)

data class Deletion(
    @SerializedName("message_id") val messageId: Long,
    @SerializedName("conversation_id") val conversationId: Long,
)

data class SyncResponse(
    val messages: List<Message> = emptyList(),
    val deletions: List<Deletion> = emptyList(),
    @SerializedName("last_id") val lastId: Long = 0,
    @SerializedName("server_time") val serverTime: String? = null,
    @SerializedName("has_more") val hasMore: Boolean = false,
)

data class UploadResponse(
    val url: String,
    @SerializedName("thumb_url") val thumbUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)

data class DMCreateRequest(@SerializedName("target_user_id") val targetUserId: Long)

data class SendMessageRequest(
    val type: String,
    val content: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("thumb_url") val thumbUrl: String? = null,
    @SerializedName("client_msg_id") val clientMsgId: String? = null,
)

data class LastReadRequest(@SerializedName("last_read_id") val lastReadId: Long)

data class RegisterRequest(
    val device: DeviceInfoPayload,
    val nickname: String,
    val username: String,
    val password: String,
    val role: String = "normal",
    val gender: String? = null,
    val age: Int? = null,
    @SerializedName("id_card_front_url") val idCardFrontUrl: String? = null,
    @SerializedName("id_card_back_url") val idCardBackUrl: String? = null,
)

data class RegisterResponse(
    val ok: Boolean = true,
    val role: String = "normal",
    @SerializedName("review_status") val reviewStatus: String = "approved",
    val message: String = "",
)

data class LoginRequest(
    val device: DeviceInfoPayload,
    val username: String,
    val password: String,
)

data class UserProfile(
    val id: Long,
    val nickname: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val role: String = "normal",
    val status: String = "active",
    val username: String? = null,
    val gender: String? = null,
    val age: Int? = null,
    val height: Int? = null,
    val weight: Int? = null,
    val hobbies: String? = null,
    val bio: String? = null,
    @SerializedName("bio_images") val bioImages: List<String>? = null,
)

data class ProfileUpdateRequest(
    val nickname: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val gender: String? = null,
    val age: Int? = null,
    val height: Int? = null,
    val weight: Int? = null,
    val hobbies: String? = null,
    val bio: String? = null,
    @SerializedName("bio_images") val bioImages: List<String>? = null,
)

data class PasswordChangeRequest(
    @SerializedName("old_password") val oldPassword: String,
    @SerializedName("new_password") val newPassword: String,
)
data class PlatformCard(
    val id: Long,
    val nickname: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val gender: String? = null,
    val age: Int? = null,
    val height: Int? = null,
    val weight: Int? = null,
    val hobbies: String? = null,
    val bio: String? = null,
    @SerializedName("bio_images") val bioImages: List<String>? = null,
)

data class Announcement(
    val id: Long,
    val audience: String,
    val content: String,
    val status: String,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("published_at") val publishedAt: String? = null,
)


data class PaymentQr(
    val id: Long,
    val method: String,
    @SerializedName("image_url") val imageUrl: String,
    val note: String? = null,
    val enabled: Boolean = false,
    @SerializedName("created_at") val createdAt: String? = null,
)

data class PaymentQrCreateRequest(
    val method: String,
    @SerializedName("image_url") val imageUrl: String,
    val note: String? = null,
)

data class PaymentQrUpdateRequest(
    @SerializedName("image_url") val imageUrl: String? = null,
    val note: String? = null,
    val enabled: Boolean? = null,
)

data class Transaction(
    val id: Long,
    @SerializedName("conversation_id") val conversationId: Long,
    @SerializedName("initiator_id") val initiatorId: Long,
    @SerializedName("initiator_nickname") val initiatorNickname: String = "",
    @SerializedName("initiator_avatar_url") val initiatorAvatarUrl: String? = null,
    @SerializedName("payer_id") val payerId: Long,
    @SerializedName("payer_nickname") val payerNickname: String = "",
    @SerializedName("payer_avatar_url") val payerAvatarUrl: String? = null,
    @SerializedName("amount_cents") val amountCents: Long,
    val status: String,
    @SerializedName("payment_method") val paymentMethod: String? = null,
    @SerializedName("qr_image_url") val qrImageUrl: String? = null,
    @SerializedName("qr_note") val qrNote: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    @SerializedName("accepted_at") val acceptedAt: String? = null,
    @SerializedName("paid_at") val paidAt: String? = null,
    @SerializedName("rejected_at") val rejectedAt: String? = null,
)

data class TransactionCreateRequest(
    @SerializedName("conversation_id") val conversationId: Long,
    @SerializedName("amount_cents") val amountCents: Long,
)

data class TransactionAcceptRequest(
    @SerializedName("payment_method") val paymentMethod: String,
)
