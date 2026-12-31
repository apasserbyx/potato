package com.potato.focus.data

import android.content.ContentValues

data class SyncSetting(
    val key: String,
    val value: String,
    val updatedAt: Long
)

/**
 * Temporary storage for the small subset of settings that participates in
 * device sync. Local-only settings stay in [SettingsStore].
 */
class SyncSettingsDao(private val helper: PotatoDatabase) {

    fun all(): List<SyncSetting> {
        val rows = mutableListOf<SyncSetting>()
        helper.readableDatabase.query(
            "sync_settings",
            arrayOf("key", "value", "updated_at"),
            "deleted_at IS NULL",
            null,
            null,
            null,
            "key ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += SyncSetting(
                    key = cursor.getString(0),
                    value = cursor.getString(1),
                    updatedAt = cursor.getLong(2)
                )
            }
        }
        return rows
    }

    fun put(key: String, value: String, updatedAt: Long = System.currentTimeMillis()) {
        helper.writableDatabase.insertWithOnConflict(
            "sync_settings",
            null,
            ContentValues().apply {
                put("key", key)
                put("value", value)
                put("updated_at", updatedAt)
            },
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun applyTo(settings: SettingsStore) {
        all().forEach { setting -> settings.applySynced(setting.key, setting.value) }
    }

    fun seedIfNeeded(settings: SettingsStore) {
        val count = helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_settings",
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        if (count > 0) return
        val now = System.currentTimeMillis()
        put(SettingsStore.KEY_DAILY_GOAL, settings.dailyGoalMinutes.toString(), now)
        HabitReminderSlot.entries
            .filter { it != HabitReminderSlot.NONE }
            .forEach { slot ->
                val minutesKey = SettingsStore.slotMinutesKey(slot) ?: return@forEach
                val enabledKey = SettingsStore.slotEnabledKey(slot) ?: return@forEach
                put(minutesKey, settings.habitSlotMinutes(slot).toString(), now)
                put(enabledKey, settings.habitSlotEnabled(slot).toString(), now)
            }
    }
}
