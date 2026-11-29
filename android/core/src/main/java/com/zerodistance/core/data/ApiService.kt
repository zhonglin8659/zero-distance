package com.zerodistance.core.data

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

interface ApiService {
    @POST("api/v1/auth/device")
    suspend fun deviceAuth(@Body body: DeviceAuthRequest): TokenResponse

    @POST("api/v1/auth/register")
    suspend fun register(@Body body: RegisterRequest): RegisterResponse

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginRequest): TokenResponse

    @GET("api/v1/users/me")
    suspend fun me(): UserProfile

    @PATCH("api/v1/users/me")
    suspend fun updateProfile(@Body body: ProfileUpdateRequest): UserProfile

    @POST("api/v1/users/me/password")
    suspend fun changePassword(@Body body: PasswordChangeRequest): Map<String, Any>

    @GET("api/v1/users/city")
    suspend fun city(
        @Query("q") q: String? = null,
        @Query("gender") gender: String? = null,
        @Query("min_age") minAge: Int? = null,
        @Query("max_age") maxAge: Int? = null,
        @Query("limit") limit: Int = 200,
    ): List<PlatformCard>

    @GET("api/v1/users/directory")
    suspend fun directory(@Query("q") query: String? = null): List<User>

    @GET("api/v1/users/{id}/card")
    suspend fun platformCard(@Path("id") userId: Long): PlatformCard

    @GET("api/v1/conversations")
    suspend fun conversations(): List<Conversation>

    @POST("api/v1/conversations/dm")
    suspend fun createDm(@Body body: DMCreateRequest): Conversation

    @DELETE("api/v1/conversations/{id}")
    suspend fun deleteConversation(@Path("id") conversationId: Long): Map<String, Any>

    @GET("api/v1/conversations/{id}/messages")
    suspend fun messages(
        @Path("id") conversationId: Long,
        @Query("before_id") beforeId: Long? = null,
        @Query("limit") limit: Int = 50,
    ): List<Message>

    @POST("api/v1/conversations/{id}/messages")
    suspend fun sendMessage(
        @Path("id") conversationId: Long,
        @Body body: SendMessageRequest,
    ): Message

    @POST("api/v1/conversations/{id}/read")
    suspend fun markRead(
        @Path("id") conversationId: Long,
        @Body body: LastReadRequest,
    ): Map<String, Any>

    @Multipart
    @POST("api/v1/uploads/image")
    suspend fun uploadImage(@Part file: MultipartBody.Part): UploadResponse

    @Multipart
    @POST("api/v1/uploads/register-image")
    suspend fun uploadRegistrationImage(@Part file: MultipartBody.Part): UploadResponse

    @GET("api/v1/announcements/active")
    suspend fun activeAnnouncement(): Announcement?

    @GET("api/v1/sync")
    suspend fun sync(
        @Query("after_id") afterId: Long = 0,
        @Query("deleted_after") deletedAfter: String? = null,
        @Query("limit") limit: Int = 500,
    ): SyncResponse

    @GET("api/v1/payment-qr/enabled")
    suspend fun enabledPaymentQr(@Query("method") method: String): PaymentQr?

    @POST("api/v1/transactions")
    suspend fun createTransaction(@Body body: TransactionCreateRequest): Transaction

    @GET("api/v1/transactions/pending")
    suspend fun pendingTransactions(): List<Transaction>

    @POST("api/v1/transactions/{id}/reject")
    suspend fun rejectTransaction(@Path("id") transactionId: Long): Transaction

    @POST("api/v1/transactions/{id}/accept")
    suspend fun acceptTransaction(
        @Path("id") transactionId: Long,
        @Body body: TransactionAcceptRequest,
    ): Transaction

    @POST("api/v1/transactions/{id}/paid")
    suspend fun payTransaction(@Path("id") transactionId: Long): Transaction
}