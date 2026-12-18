package com.callhelper

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

/** All the settings you can change on the Settings screen. */
object Prefs {

    const val NAME = "name"
    const val MSG_DRIVING = "msg_driving"
    const val MSG_MEETING = "msg_meeting"
    const val MSG_BUSY = "msg_busy"
    const val MSG_CALLBACK = "msg_callback"
    const val MSG_CLASS = "msg_class"
    const val REMINDER_MINUTES = "reminder_minutes"
    const val IMPORTANT = "important"
    const val AUTO_ANSWER_IMPORTANT = "auto_answer_important"
    const val NO_SMS_UNKNOWN = "no_sms_unknown"
    const val CLASS_ON = "class_on"
    const val CLASS_TIME = "class_time"
    const val CLASS_DAYS = "class_days"      // 7 letters, Monday..Sunday, "1" = on
    const val READ_SMS = "read_sms"
    const val SUMMARY = "summary"

    val DEFAULT_TEXT = mapOf(
        NAME to "",
        MSG_DRIVING to "Hello, I am driving right now and cannot take your call. I will call you back as soon as I can. Thank you for your patience.",
        MSG_MEETING to "Hello, I am in a meeting right now and cannot take your call. I will call you back once it is over. Thank you for understanding.",
        MSG_BUSY to "Hello, I am busy with some important work at the moment. I will call you back as soon as I am free. Thank you for understanding.",
        MSG_CALLBACK to "Hello, sorry I could not take your call right now. I will call you back shortly. Thank you.",
        MSG_CLASS to "Hello, I am in class right now and cannot take your call. I will call you back after class. Thank you for understanding.",
        REMINDER_MINUTES to "30",
        IMPORTANT to "",
        CLASS_TIME to "09:00-16:30",
        CLASS_DAYS to "1111110"
    )

    val DEFAULT_SWITCH = mapOf(
        AUTO_ANSWER_IMPORTANT to false,
        NO_SMS_UNKNOWN to true,
        CLASS_ON to false,
        READ_SMS to true,
        SUMMARY to true
    )

    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("call_helper", Context.MODE_PRIVATE)

    fun text(c: Context, key: String): String = sp(c).getString(key, null) ?: DEFAULT_TEXT[key] ?: ""

    fun on(c: Context, key: String): Boolean = sp(c).getBoolean(key, DEFAULT_SWITCH[key] ?: false)

    /** The SMS text, with your name added at the end if you set one. */
    fun smsText(c: Context, body: String): String {
        val name = text(c, NAME).trim()
        return if (name.isEmpty()) body else "$body\n- $name"
    }

    fun reminderMinutes(c: Context): Int = text(c, REMINDER_MINUTES).trim().toIntOrNull()?.coerceIn(0, 600) ?: 0

    fun importantNames(c: Context): List<String> =
        text(c, IMPORTANT).split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun isImportant(c: Context, callerName: String?): Boolean {
        if (callerName.isNullOrBlank()) return false
        val n = callerName.lowercase()
        return importantNames(c).any { n == it || n.contains(it) }
    }

    /** Returns start and end as minutes after midnight, or null if the time is written wrongly. */
    private fun classRange(c: Context): Pair<Int, Int>? {
        val parts = text(c, CLASS_TIME).replace(" ", "").split("-")
        if (parts.size != 2) return null
        fun toMin(s: String): Int? {
            val hm = s.split(":")
            if (hm.size != 2) return null
            val h = hm[0].toIntOrNull() ?: return null
            val m = hm[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }
        val a = toMin(parts[0]) ?: return null
        val b = toMin(parts[1]) ?: return null
        return if (a < b) a to b else null
    }

    fun isClassTimeValid(c: Context) = classRange(c) != null

    fun isClassTimeNow(c: Context): Boolean {
        if (!on(c, CLASS_ON)) return false
        val range = classRange(c) ?: return false
        val cal = Calendar.getInstance()
        // Calendar: Sunday=1 ... Saturday=7  ->  our index: Monday=0 ... Sunday=6
        val dayIndex = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val days = text(c, CLASS_DAYS)
        if (days.getOrNull(dayIndex) != '1') return false
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return now >= range.first && now < range.second
    }

    /** Time (in millis) when today's class ends, or null. */
    fun classEndMillis(c: Context): Long? {
        val range = classRange(c) ?: return null
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, range.second / 60)
        cal.set(Calendar.MINUTE, range.second % 60)
        cal.set(Calendar.SECOND, 0)
        return cal.timeInMillis
    }
}
