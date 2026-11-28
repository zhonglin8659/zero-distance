package com.zerodistance.admin.data

import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import retrofit2.HttpException

object AdminRepository {
    private val service: AdminApiService by lazy {
        ApiClient.create(AdminApiService::class.java)
    }

    val api: AdminApiService get() = service

    suspend fun login(username: String, password: String): Result<AdminUserLogin> {
        return try {
            val response = service.adminLogin(AdminLoginRequest(username, password))
            AdminSessionStore.token = response.accessToken
            Result.success(AdminUserLogin(response.user, response.accessToken))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun logout() {
        AdminSessionStore.clear()
    }

    fun readableError(error: Throwable): String = AuthRepository.readableError(error)

    fun isSessionInvalid(error: Throwable): Boolean =
        error is HttpException && (error.code() == 401 || error.code() == 403)
}