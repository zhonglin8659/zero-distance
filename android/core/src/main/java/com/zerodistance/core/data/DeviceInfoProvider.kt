package com.zerodistance.core.data

import android.content.Context
import android.os.Build
import android.provider.Settings

object DeviceInfoProvider {
    fun build(context: Context): DeviceInfoPayload {
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        )?.takeIf { it.isNotBlank() } ?: SessionStore.fallbackDeviceId(context)

        val appVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()

        return DeviceInfoPayload(
            android_id = androidId,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            fingerprint = Build.FINGERPRINT.orEmpty(),
            app_version = appVersion,
        )
    }
}