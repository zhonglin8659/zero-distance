package com.zerodistance.core.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

object SessionStore {
    private const val PREFS = "zero_distance_session"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_ROLE = "role"
    private const val KEY_FALLBACK_DEVICE = "fallback_device_id"
    private const val KEY_ACCOUNT = "account"

    private lateinit var prefs: SharedPreferences

    private val ready: Boolean get() = ::prefs.isInitialized

    fun init(context: Context) {
        val app = context.applicationContext
        prefs = try {
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app,
                PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            // Keystore 异常时兜底，避免应用无法启动。
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    var token: String?
        get() = if (ready) prefs.getString(KEY_TOKEN, null) else null
        set(value) {
            if (ready) prefs.edit().putString(KEY_TOKEN, value).apply()
        }

    var userId: Long
        get() = if (ready) prefs.getLong(KEY_USER_ID, 0L) else 0L
        private set(value) {
            if (ready) prefs.edit().putLong(KEY_USER_ID, value).apply()
        }

    var nickname: String
        get() = if (ready) (prefs.getString(KEY_NICKNAME, "") ?: "") else ""
        private set(value) {
            if (ready) prefs.edit().putString(KEY_NICKNAME, value).apply()
        }

    var role: String
        get() = if (ready) (prefs.getString(KEY_ROLE, "normal") ?: "normal") else "normal"
        private set(value) {
            if (ready) prefs.edit().putString(KEY_ROLE, value).apply()
        }

    /** 最近一次登录/注册使用的账号，用于登录页预填。 */
    var account: String
        get() = if (ready) (prefs.getString(KEY_ACCOUNT, "") ?: "") else ""
        set(value) {
            if (ready) prefs.edit().putString(KEY_ACCOUNT, value.trim()).apply()
        }

    val isNormal: Boolean get() = role == "normal"
    val isPlatform: Boolean get() = role == "platform"
    val isAdmin: Boolean get() = role == "super_admin"

    fun authHeader(): String? = token?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    fun saveAuth(response: TokenResponse) {
        token = response.accessToken
        updateUser(response.user)
    }

    fun updateUser(user: User) {
        userId = user.id
        nickname = user.nickname
        role = user.role
    }

    fun clearUser() {
        token = null
        userId = 0L
        nickname = ""
        role = "normal"
    }

    fun fallbackDeviceId(context: Context): String {
        if (!ready) init(context)
        val existing = prefs.getString(KEY_FALLBACK_DEVICE, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_FALLBACK_DEVICE, generated).apply()
        return generated
    }
}