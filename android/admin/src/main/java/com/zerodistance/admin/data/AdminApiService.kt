package com.zerodistance.admin.data

import com.zerodistance.core.data.Announcement
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.data.PasswordChangeRequest
import com.zerodistance.core.data.ProfileUpdateRequest
import com.zerodistance.core.data.UserProfile
import com.zerodistance.core.data.UploadResponse
import com.zerodistance.core.data.User
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface AdminApiService {
    @POST("api/v1/auth/admin/login")
    suspend fun adminLogin(@Body body: AdminLoginRequest): AdminTokenResponse

    @GET("api/v1/admin/users")
    suspend fun adminUsers(
        @Header("Authorization") authorization: String,
        @Query("q") query: String? = null,
        @Query("role") role: String? = null,
        @Query("status") status: String? = null,
        @Query("limit") limit: Int? = null,
    ): List<AdminUser>

    @GET("api/v1/admin/users/{id}/conversations")
    suspend fun adminUserConversations(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
    ): List<Conversation>

    @POST("api/v1/admin/users/{id}/ban")
    suspend fun banUser(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
        @Body body: BanRequest,
    ): AdminUser

    @POST("api/v1/admin/users/{id}/unban")
    suspend fun unbanUser(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
    ): AdminUser

    @POST("api/v1/admin/users/{id}/role")
    suspend fun updateRole(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
        @Body body: RoleUpdateRequest,
    ): AdminUser

    @POST("api/v1/admin/users/{id}/approve")
    suspend fun approveUser(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
    ): AdminUser

    @POST("api/v1/admin/users/{id}/reject")
    suspend fun rejectUser(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
    ): AdminUser

    @POST("api/v1/admin/users/{id}/message")
    suspend fun sendAdminMessage(
        @Header("Authorization") authorization: String,
        @Path("id") userId: Long,
        @Body body: AdminMessageCreateRequest,
    ): AdminMessage

    @Multipart
    @POST("api/v1/uploads/image")
    suspend fun uploadImage(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
    ): UploadResponse

    @GET("api/v1/admin/groups")
    suspend fun adminGroups(
        @Header("Authorization") authorization: String,
    ): List<Conversation>

    @DELETE("api/v1/admin/groups/{id}")
    suspend fun dissolveGroup(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
    ): Map<String, Any>

    @GET("api/v1/admin/dm-conversations")
    suspend fun dmConversations(
        @Header("Authorization") authorization: String,
        @Query("q") query: String? = null,
    ): List<AdminConversationOverview>

    @POST("api/v1/admin/groups")
    suspend fun createGroup(
        @Header("Authorization") authorization: String,
        @Body body: GroupCreateRequest,
    ): Conversation

    @POST("api/v1/admin/conversations/{id}/members")
    suspend fun addMembers(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
        @Body body: MemberAddRequest,
    ): List<User>

    @DELETE("api/v1/admin/conversations/{id}/members/{userId}")
    suspend fun removeMember(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
        @Path("userId") userId: Long,
    ): Map<String, Any>

    @GET("api/v1/conversations/{id}/members")
    suspend fun members(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
    ): List<User>

    @GET("api/v1/admin/conversations/{id}/messages")
    suspend fun adminMessages(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
        @Query("q") query: String? = null,
        @Query("before_id") beforeId: Long? = null,
        @Query("limit") limit: Int = 100,
    ): List<AdminMessage>

    @DELETE("api/v1/admin/messages/{id}")
    suspend fun deleteMessage(
        @Header("Authorization") authorization: String,
        @Path("id") messageId: Long,
        @Query("silent") silent: Boolean = true,
    ): AdminMessage

    @GET("api/v1/conversations")
    suspend fun conversations(
        @Header("Authorization") authorization: String,
    ): List<Conversation>

    @DELETE("api/v1/conversations/{id}")
    suspend fun deleteConversation(
        @Header("Authorization") authorization: String,
        @Path("id") conversationId: Long,
    ): Map<String, Any>

    @GET("api/v1/admin/announcements")
    suspend fun announcements(
        @Header("Authorization") authorization: String,
        @Query("audience") audience: String? = null,
    ): List<Announcement>

    @POST("api/v1/admin/announcements")
    suspend fun createAnnouncement(
        @Header("Authorization") authorization: String,
        @Body body: AnnouncementCreateRequest,
    ): Announcement

    @POST("api/v1/admin/announcements/{id}/publish")
    suspend fun publishAnnouncement(
        @Header("Authorization") authorization: String,
        @Path("id") announcementId: Long,
    ): Announcement

    @POST("api/v1/admin/announcements/{id}/stop")
    suspend fun stopAnnouncement(
        @Header("Authorization") authorization: String,
        @Path("id") announcementId: Long,
    ): Announcement

    @PATCH("api/v1/admin/announcements/{id}")
    suspend fun updateAnnouncement(
        @Header("Authorization") authorization: String,
        @Path("id") announcementId: Long,
        @Body body: AnnouncementUpdateRequest,
    ): Announcement

    @DELETE("api/v1/admin/announcements/{id}")
    suspend fun deleteAnnouncement(
        @Header("Authorization") authorization: String,
        @Path("id") announcementId: Long,
    ): Map<String, Any>

    @GET("api/v1/admin/service/status")
    suspend fun serviceStatus(
        @Header("Authorization") authorization: String,
    ): PlatformServiceStatus

    @POST("api/v1/admin/service/terminate")
    suspend fun terminateService(
        @Header("Authorization") authorization: String,
        @Body body: ServiceTerminateRequest,
    ): PlatformServiceStatus

    @POST("api/v1/admin/service/restore")
    suspend fun restoreService(
        @Header("Authorization") authorization: String,
        @Body body: ServiceTerminateRequest,
    ): PlatformServiceStatus

    @GET("api/v1/users/me")
    suspend fun me(
        @Header("Authorization") authorization: String,
    ): UserProfile

    @PATCH("api/v1/users/me")
    suspend fun updateMe(
        @Header("Authorization") authorization: String,
        @Body body: ProfileUpdateRequest,
    ): UserProfile

    @POST("api/v1/users/me/password")
    suspend fun changePassword(
        @Header("Authorization") authorization: String,
        @Body body: PasswordChangeRequest,
    ): Map<String, Any>

    @GET("api/v1/admin/payment-qr")
    suspend fun paymentQrs(
        @Header("Authorization") authorization: String,
        @Query("method") method: String? = null,
    ): List<PaymentQr>

    @POST("api/v1/admin/payment-qr")
    suspend fun createPaymentQr(
        @Header("Authorization") authorization: String,
        @Body body: PaymentQrCreateRequest,
    ): PaymentQr

    @PATCH("api/v1/admin/payment-qr/{id}")
    suspend fun updatePaymentQr(
        @Header("Authorization") authorization: String,
        @Path("id") qrId: Long,
        @Body body: PaymentQrUpdateRequest,
    ): PaymentQr

    @DELETE("api/v1/admin/payment-qr/{id}")
    suspend fun deletePaymentQr(
        @Header("Authorization") authorization: String,
        @Path("id") qrId: Long,
    ): Map<String, Any>

    @GET("api/v1/admin/transactions")
    suspend fun adminTransactions(
        @Header("Authorization") authorization: String,
        @Query("status") status: String? = null,
        @Query("q") query: String? = null,
    ): List<AdminTransaction>

    @GET("api/v1/admin/transactions/summary")
    suspend fun transactionSummary(
        @Header("Authorization") authorization: String,
    ): AdminTransactionSummary
}