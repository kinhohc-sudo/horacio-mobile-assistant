package com.gbdstudio.horacio

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** ISO UTC presence timestamps, compatible with Android 7 without desugaring. */
internal object PresenceFreshness {
    fun fresh(value: String, now: Long): Boolean {
        val pattern = when {
            value.matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z")) -> "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
            value.matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")) -> "yyyy-MM-dd'T'HH:mm:ss'Z'"
            else -> return false
        }
        val parser = SimpleDateFormat(pattern, Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC"); isLenient = false
        }
        val position = ParsePosition(0)
        val date = parser.parse(value, position) ?: return false
        return position.index == value.length && date.time <= now && now - date.time < 25_000
    }
}
