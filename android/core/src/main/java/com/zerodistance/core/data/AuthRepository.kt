package com.zerodistance.core.data

import android.content.Context
import android.net.Uri
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.IOException

object AuthRepository {
    suspend fun ensureLogin(context: Context): Result<User> {
        if (!SessionStore.token.isNullOrBlank()) {
            try {
                val me = ApiClient.api.me()
                val user = User(me.id, me.nickname, me.avatarUrl, me.role)
                SessionStore.updateUser(user)
                return Result.success(user)
            } catch (e: HttpException) {
                if (e.code() != 401) return Result.failure(e)
                SessionStore.clearUser()
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        return try {
            val response = ApiClient.api.deviceAuth(
                DeviceAuthRequest(DeviceInfoProvider.build(context))
            )
            SessionStore.saveAuth(response)
            Result.success(response.user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun register(
        context: Context,
        nickname: String,
        username: String,
        password: String,
        role: String,
        gender: String?,
        age: Int?,
        idCardFrontUrl: String?,
        idCardBackUrl: String?,
    ): Result<RegisterResponse> {
        return try {
            val response = ApiClient.api.register(
                RegisterRequest(
                    device = DeviceInfoProvider.build(context),
                    nickname = nickname,
                    username = username,
                    password = password,
                    role = role,
                    gender = gender,
                    age = age,
                    idCardFrontUrl = idCardFrontUrl,
                    idCardBackUrl = idCardBackUrl,
                )
            )
            // 注册成功后清空旧登录态：普通用户回到登录页，平台用户等待审核
            SessionStore.clearUser()
            SessionStore.account = username
            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun login(context: Context, username: String, password: String): Result<User> {
        return try {
            val response = ApiClient.api.login(
                LoginRequest(DeviceInfoProvider.build(context), username, password)
            )
            SessionStore.saveAuth(response)
            SessionStore.account = username
            Result.success(response.user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadIdPhoto(context: Context, uri: Uri): Result<String> {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return Result.failure(IOException("无法读取图片"))
            val body = bytes.toRequestBody("image/*".toMediaType())
            val part = MultipartBody.Part.createFormData("file", "idcard.jpg", body)
            val response = ApiClient.api.uploadRegistrationImage(part)
            Result.success(response.url)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateProfile(body: ProfileUpdateRequest): Result<UserProfile> {
        return try {
            val profile = ApiClient.api.updateProfile(body)
            SessionStore.updateUser(User(profile.id, profile.nickname, profile.avatarUrl, profile.role))
            Result.success(profile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun changePassword(oldPassword: String, newPassword: String): Result<Unit> {
        return try {
            ApiClient.api.changePassword(PasswordChangeRequest(oldPassword, newPassword))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadAvatar(context: Context, uri: Uri): Result<String> {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return Result.failure(IOException("无法读取图片"))
            val body = bytes.toRequestBody("image/*".toMediaType())
            val part = MultipartBody.Part.createFormData("file", "avatar.jpg", body)
            val response = ApiClient.api.uploadImage(part)
            Result.success(response.url)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun logout() {
        SessionStore.clearUser()
        RealtimeClient.disconnect()
    }

    fun readableError(error: Throwable): String {
        if (error is HttpException) {
            val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
            val detail = body?.let {
                runCatching {
                    val json = JsonParser.parseString(it).asJsonObject
                    val d = json.get("detail")
                    if (d != null && d.isJsonArray) {
                        d.asJsonArray.firstOrNull()?.asJsonObject?.get("msg")?.asString
                    } else {
                        d?.asString
                    }
                }.getOrNull()
            }
            if (!detail.isNullOrBlank()) return detail
            return when (error.code()) {
                401 -> "账号或密码错误"
                403 -> "没有权限执行该操作"
                404 -> "内容不存在"
                422 -> "提交的信息格式不正确"
                else -> "请求失败（${error.code()}）"
            }
        }
        return error.message?.takeIf { it.isNotBlank() } ?: "网络连接失败"
    }
}