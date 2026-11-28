package com.zerodistance.admin.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object AdminSessionStore {
    private const val PREFS = "zero_distance_admin"
    private const val KEY_TOKEN = "admin_token"

    private lateinit var prefs: SharedPreferences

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
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_TOKEN, value).apply()

    val isLoggedIn: Boolean get() = !token.isNullOrBlank()

    fun adminHeader(): String? = token?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    fun clear() {
        token = null
    }
}