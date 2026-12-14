package com.mediahub.app

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One photo or video. Works for MediaStore (content://) and private files (file://). */
data class MediaFile(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val size: Long,
    val dateMillis: Long,
    val folder: String,
    val durationMs: Long = 0L,
) {
    val key: String get() = uri.toString()
    val source: String get() = sourceFromFolder(folder)
}

enum class Access { FULL, PARTIAL, NONE }

/** Guess the "source app" from the folder (RELATIVE_PATH) the file lives in. */
fun sourceFromFolder(folder: String): String {
    val f = folder.lowercase(Locale.ROOT)
    return when {
        f == "private" -> "خاص"
        "whatsapp" in f -> "WhatsApp"
        "telegram" in f -> "Telegram"
        "instagram" in f -> "Instagram"
        "facebook" in f || "messenger" in f -> "Facebook"
        "tiktok" in f -> "TikTok"
        "snapchat" in f -> "Snapchat"
        "screenshot" in f -> "لقطات الشاشة"
        "screenrecord" in f -> "تسجيل الشاشة"
        "download" in f -> "التحميلات"
        f.startsWith("dcim") -> "الكاميرا"
        else -> folder.trimEnd('/').substringAfterLast('/').ifEmpty { "أخرى" }
    }
}

private val arLocale: Locale = Locale.forLanguageTag("ar-MA")

private fun sameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

fun dayHeader(ms: Long): String {
    val d = Calendar.getInstance().apply { timeInMillis = ms }
    if (sameDay(Calendar.getInstance(), d)) return "اليوم"
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (sameDay(yesterday, d)) return "أمس"
    return SimpleDateFormat("EEEE d MMMM yyyy", arLocale).format(Date(ms))
}

fun timeOf(ms: Long): String = SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(ms))

fun fullDate(ms: Long): String =
    SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.ENGLISH).format(Date(ms))

fun formatSize(b: Long): String = when {
    b >= (1L shl 30) -> "%.2f GB".format(Locale.ENGLISH, b / 1073741824.0)
    b >= (1L shl 20) -> "%.1f MB".format(Locale.ENGLISH, b / 1048576.0)
    b >= (1L shl 10) -> "%d KB".format(Locale.ENGLISH, b shr 10)
    else -> "$b B"
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    val m = s / 60
    val h = m / 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ENGLISH, h, m % 60, s % 60)
    else "%d:%02d".format(Locale.ENGLISH, m, s % 60)
}
