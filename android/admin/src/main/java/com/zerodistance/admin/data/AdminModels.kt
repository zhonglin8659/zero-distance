package com.zerodistance.admin.data

import com.google.gson.annotations.SerializedName
import com.zerodistance.core.data.User

data class AdminLoginRequest(val username: String, val password: String)

data class AdminTokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String = "bearer",
    @SerializedName("expires_in") val expiresIn: Long = 0,
    val user: User,
)

data class AdminUserLogin(val user: User, val token: String)

data class AdminUser(
    val id: Long,
    val nickname: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val role: String,
    val status: String,
    @SerializedName("review_status") val reviewStatus: String = "approved",
    @SerializedName("is_shadow") val isShadow: Boolean = false,
    @SerializedName("device_key") val deviceKey: String? = null,
    @SerializedName("ban_reason") val banReason: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("last_seen_at") val lastSeenAt: String? = null,
)

data class AdminMessage(
    val id: Long,
    @SerializedName("conversation_id") val conversationId: Long,
    @SerializedName("sender_id") val senderId: Long? = null,
    @SerializedName("sender_public_id") val senderPublicId: String = "",
    @SerializedName("sender_name") val senderName: String = "",
    @SerializedName("sender_avatar_url") val senderAvatarUrl: String? = null,
    val type: String,
    val content: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("client_msg_id") val clientMsgId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val deleted: Boolean = false,
    @SerializedName("deleted_at") val deletedAt: String? = null,
    @SerializedName("deleted_by") val deletedBy: Long? = null,
    @SerializedName("deleted_silent") val deletedSilent: Boolean = false,
)

data class GroupCreateRequest(
    val title: String,
    @SerializedName("member_ids") val memberIds: List<Long> = emptyList(),
)

data class MemberAddRequest(@SerializedName("user_ids") val userIds: List<Long>)

data class BanRequest(val reason: String)

data class RoleUpdateRequest(val role: String)

data class AdminMessageCreateRequest(
    val type: String = "text",
    val content: String? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
)
data class AnnouncementCreateRequest(
    val audience: String,
    val content: String,
)

data class AnnouncementUpdateRequest(
    val content: String,
)

data class ConversationParticipant(
    val id: Long,
    val nickname: String,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val role: String,
)

data class AdminConversationOverview(
    val id: Long,
    val type: String = "dm",
    val title: String = "",
    val participants: List<ConversationParticipant> = emptyList(),
    @SerializedName("last_message") val lastMessage: AdminMessage? = null,
    @SerializedName("last_message_at") val lastMessageAt: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
)


data class ServiceTerminateRequest(val password: String)

data class PlatformServiceStatus(
    val terminated: Boolean = false,
    @SerializedName("terminated_at") val terminatedAt: String? = null,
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

data class AdminTransaction(
    val id: Long,
    @SerializedName("conversation_id") val conversationId: Long,
    @SerializedName("initiator_id") val initiatorId: Long,
    @SerializedName("initiator_nickname") val initiatorNickname: String = "",
    @SerializedName("payer_id") val payerId: Long,
    @SerializedName("payer_nickname") val payerNickname: String = "",
    @SerializedName("amount_cents") val amountCents: Long,
    val status: String,
    @SerializedName("payment_method") val paymentMethod: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    @SerializedName("accepted_at") val acceptedAt: String? = null,
    @SerializedName("paid_at") val paidAt: String? = null,
    @SerializedName("rejected_at") val rejectedAt: String? = null,
)

data class AdminTransactionSummary(
    @SerializedName("total_count") val totalCount: Int = 0,
    @SerializedName("paid_count") val paidCount: Int = 0,
    @SerializedName("accepted_count") val acceptedCount: Int = 0,
    @SerializedName("pending_count") val pendingCount: Int = 0,
    @SerializedName("rejected_count") val rejectedCount: Int = 0,
    @SerializedName("paid_total_cents") val paidTotalCents: Long = 0,
)
