package com.example.data.supabase

import com.example.data.model.NotificationGroup
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object SupabaseDateFormatter {

    private fun parseIso(raw: String?): Date? {
        if (raw.isNullOrBlank() || raw == "null") return null
        val cleaned = raw.trim()
            .replace(Regex("\\.(\\d{3})\\d+"), ".$1")
            .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            .replace("Z", "+0000")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (p in patterns) {
            runCatching {
                val sdf = SimpleDateFormat(p, Locale.US)
                if (!p.endsWith("Z")) sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(cleaned)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    fun parseIsoToMillis(raw: String?): Long? = parseIso(raw)?.time

    fun formatDateTime(raw: String?, fallback: String = "TBA"): String {
        val date = parseIso(raw) ?: return fallback
        return SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(date)
    }

    fun formatDate(raw: String?, fallback: String = ""): String {
        val date = parseIso(raw) ?: return fallback
        return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(date)
    }

    fun formatTime(raw: String?, fallback: String = ""): String {
        val date = parseIso(raw) ?: return fallback
        return SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
    }

    fun notificationGroup(raw: String?): NotificationGroup {
        val date = parseIso(raw) ?: return NotificationGroup.TODAY
        val today = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return if (today.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            today.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
        ) {
            NotificationGroup.TODAY
        } else {
            NotificationGroup.YESTERDAY
        }
    }
}
