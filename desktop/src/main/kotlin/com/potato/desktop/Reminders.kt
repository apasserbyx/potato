package com.potato.desktop

import com.potato.sync.Book
import com.potato.sync.Row
import com.potato.sync.str
import org.json.JSONObject
import java.time.LocalDateTime

internal enum class Reminder(val label: String) {
    NONE("关闭"), MORNING("早间"), AFTERNOON("午间"), EVENING("晚间"), INDEPENDENT("独立时间");

    fun applyTo(data: JSONObject, minutes: Int?) {
        if (this == INDEPENDENT) require(minutes != null && minutes in 0..1439)
        data.put("reminderEnabled",this != NONE)
            .put("reminderMode",if (this == INDEPENDENT) "INDEPENDENT" else "SLOT")
            .put("reminderSlot",if (this == INDEPENDENT) "NONE" else name)
            .put("reminderMinutes",if (this == INDEPENDENT) minutes else -1)
    }

    fun minutes(book: Book, custom: Int?): Int? = when (this) {
        NONE -> null
        INDEPENDENT -> custom?.takeIf { it in 0..1439 }
        else -> {
            val key = "habit_${name.lowercase()}"
            if (book.pref("${key}_enabled") == "true") book.pref("${key}_minutes").toIntOrNull() else null
        }
    }

    companion object {
        fun read(data: JSONObject?): Reminder = when {
            data == null || !data.optBoolean("reminderEnabled") -> NONE
            data.str("reminderMode") == "INDEPENDENT" -> INDEPENDENT
            else -> entries.firstOrNull { it.name == data.str("reminderSlot") } ?: NONE
        }
    }
}

internal fun reminders(store: Store, book: Book, now: LocalDateTime): List<String> {
    if (store.value("remind") != "yes") return emptyList()
    val date = now.toLocalDate()
    val minute = now.hour * 60 + now.minute
    return book.activeHabits().filter { habit ->
        val reminder = Reminder.read(habit.data)
        reminder.minutes(book,habit.data.optInt("reminderMinutes",-1)) == minute &&
            habit.scheduled(date) && book.progress(habit,date.toString()).status == "PENDING"
    }.map(Row::title)
}
