package com.zerodistance.core.util

import android.content.Context
import android.widget.Toast
import com.zerodistance.core.BuildConfig
import com.zerodistance.core.R
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun showToast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

fun initialOf(name: String): String {
    val trimmed = name.trim()
    return if (trimmed.isEmpty()) "?" else trimmed.substring(0, 1).uppercase()
}

fun avatarColorFor(id: Long): Int {
    val colors = intArrayOf(
        R.color.avatarBlue,
        R.color.avatarGreen,
        R.color.avatarOrange,
        R.color.avatarPurple
    )
    return colors[(id and 0x7fffffff).toInt() % colors.size]
}

fun formatTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        val zoned = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
        if (zoned.toLocalDate() == LocalDate.now()) {
            zoned.format(DateTimeFormatter.ofPattern("HH:mm"))
        } else {
            zoned.format(DateTimeFormatter.ofPattern("MM-dd"))
        }
    }.getOrDefault("")
}

fun fullImageUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    return BuildConfig.API_BASE_URL.trimEnd('/') + path
}

fun roleLabel(role: String): String = when (role) {
    "platform" -> "平台用户"
    "super_admin" -> "超级管理员"
    "platform_service" -> "平台客服"
    else -> "普通用户"
}

fun statusLabel(status: String): String = if (status == "banned") "已封禁" else "正常"

fun messagePreview(type: String, content: String?, deleted: Boolean): String {
    if (deleted) return "消息已删除"
    return if (type == "image") "[图片]" else content.orEmpty()
}


fun parseIsoMillis(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
}

/** 聊天界面的时间分隔文案（微信风格）：当天只显示 HH:mm，昨天/更早显示日期。 */
fun formatChatTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        val zoned = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
        val today = LocalDate.now()
        val date = zoned.toLocalDate()
        val time = zoned.format(DateTimeFormatter.ofPattern("HH:mm"))
        when {
            date == today -> time
            date == today.minusDays(1) -> "昨天 $time"
            date.year == today.year -> zoned.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
            else -> zoned.format(DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm"))
        }
    }.getOrDefault("")
}


fun formatYuan(cents: Long): String {
    val sign = if (cents < 0) "-" else ""
    val abs = kotlin.math.abs(cents)
    return "%s%d.%02d".format(sign, abs / 100, abs % 100)
}

fun parseYuanToCents(input: String): Long? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    return runCatching {
        val value = java.math.BigDecimal(trimmed)
        if (value <= java.math.BigDecimal.ZERO) return null
        val cents = value.multiply(java.math.BigDecimal(100))
            .setScale(0, java.math.RoundingMode.HALF_UP)
        cents.toLong()
    }.getOrNull()
}
