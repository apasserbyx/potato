package com.potato.focus.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import com.potato.sync.*

/**
 * Exports and merges the business-data subset that participates in device
 * sync. Media files, device settings and the running timer are deliberately
 * excluded.
 */
class SyncDao(private val helper: PotatoDatabase) {

    fun deviceId(): String = syncMeta("device_id") ?: UUID.randomUUID().toString().also {
        putSyncMeta("device_id", it)
    }

    fun deviceName(): String = syncMeta("device_name") ?: "Potato Device"

    fun setDeviceName(name: String) {
        putSyncMeta("device_name", name.ifBlank { "Potato Device" })
    }

    fun snapshot() = JSONObject().apply {
        val db = helper.readableDatabase
        put("sessions", exportSessions(db))
        put("tasks", exportTasks(db))
        put("presets", exportPresets(db))
        put("habits", exportHabits(db))
        put("settings", exportSettings(db))
    }

    // Merge is shared with Windows. Only project validated winners into the Android tables.
    fun project(book: Book, changes: List<Row>) {
        val db = helper.writableDatabase
        check(db.inTransaction())
        fun upsert(table: String, id: String, values: ContentValues) {
            if (db.update(table, values, "sync_id=?", arrayOf(id)) == 0)
                db.insertOrThrow(table, null, values)
        }
        for (r in changes) {
            val o = r.data
            when (r.kind) {
                "tasks" -> upsert("tasks", r.id, taskValues(o, r.id))
                "presets" -> upsert("presets", r.id, presetValues(o, r.id))
                "habits" -> upsert("habits", r.id, habitValues(o, r.id))
                "settings" -> db.insertWithOnConflict("sync_settings", null, ContentValues().apply {
                    put("key", r.id)
                    put("value", o.getString("value"))
                    put("updated_at", r.time)
                }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it >= 0) }
            }
        }
        if (changes.any { it.kind == "presets" }) {
            db.execSQL("UPDATE presets SET is_default = CASE WHEN sync_id = ? THEN 1 ELSE 0 END",
                arrayOf(book.defaultPreset()?.id.orEmpty()))
        }
        val habits = idMap(db, "habits")
        val tasks = idMap(db, "tasks")
        val presets = idMap(db, "presets")
        for (r in changes.filter { it.kind == "sessions" }) {
            upsert("sessions", r.id, sessionValues(r.data, r.id, tasks, presets, habits))
        }
        val changedHabits = changes.filter { it.kind == "habits" }.map { it.id }.toSet()
        val changedDates = changes.filter { it.kind == "events" }
            .map { it.data.str("habitSyncId") to it.data.str("date") }.toSet()
        val groups = book.delta(0).filter { it.kind == "events" }
            .groupBy { it.data.str("habitSyncId") to it.data.str("date") }
        for ((key, rows) in groups) {
            val (id, date) = key
            if (id !in changedHabits && key !in changedDates) continue
            val habit = book.get("habits", id) ?: error("缺少习惯")
            val localId = habits.getValue(id)
            val active = rows.filterNot { it.deleted }
            val progress = book.progress(habit, date, active)
            val values = ContentValues().apply {
                put("count_value", progress.count)
                put("focused_seconds", progress.seconds)
                put("status", progress.status)
                put("completed_at", progress.completed)
                put("source", if (active.any { it.data.str("action") == "TIME" }) "timer" else "manual")
                put("updated_at", rows.maxOf { it.time })
                putNullable("deleted_at", if (active.isEmpty()) rows.maxOf { it.time } else null)
            }
            if (db.update("habit_logs", values, "habit_id=? AND date=?", arrayOf(localId.toString(), date)) == 0) {
                values.put("habit_id", localId)
                values.put("date", date)
                values.put("sync_id", uid())
                db.insertOrThrow("habit_logs", null, values)
            }
        }
    }

    private fun syncMeta(key: String): String? {
        helper.readableDatabase.query(
            "sync_meta", arrayOf("value"), "key = ?", arrayOf(key),
            null, null, null
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun putSyncMeta(key: String, value: String) {
        helper.writableDatabase.insertWithOnConflict(
            "sync_meta",
            null,
            ContentValues().apply {
                put("key", key)
                put("value", value)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun exportSessions(db: SQLiteDatabase): JSONArray {
        val rows = JSONArray()
        val sql = """
            SELECT s.mode, s.status, s.started_at, s.ended_at, s.planned_seconds,
                   s.focused_seconds, s.paused_seconds, s.task_title, s.tag, s.mood,
                   s.note, s.source, s.edited_at, s.sync_id, s.updated_at, s.deleted_at,
                   t.sync_id AS task_sync_id, p.sync_id AS preset_sync_id,
                   h.sync_id AS habit_sync_id
            FROM sessions s
            LEFT JOIN tasks t ON t.id = s.task_id
            LEFT JOIN presets p ON p.id = s.preset_id
            LEFT JOIN habits h ON h.id = s.habit_id
            WHERE (s.status IN ('COMPLETED', 'PARTIAL') OR s.deleted_at IS NOT NULL)

            ORDER BY s.updated_at ASC
        """.trimIndent()
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                rows.put(JSONObject().apply {
                    put("syncId", c.str("sync_id"))
                    put("mode", c.str("mode"))
                    put("status", c.str("status"))
                    put("startedAt", c.long("started_at"))
                    put("endedAt", c.nullableLong("ended_at") ?: JSONObject.NULL)
                    put("plannedSeconds", c.int("planned_seconds"))
                    put("focusedSeconds", c.int("focused_seconds"))
                    put("pausedSeconds", c.int("paused_seconds"))
                    put("taskSyncId", c.nullableString("task_sync_id") ?: JSONObject.NULL)
                    put("presetSyncId", c.nullableString("preset_sync_id") ?: JSONObject.NULL)
                    put("habitSyncId", c.nullableString("habit_sync_id") ?: JSONObject.NULL)
                    put("taskTitle", c.str("task_title"))
                    put("tag", c.str("tag"))
                    put("mood", c.nullableLong("mood") ?: JSONObject.NULL)
                    put("note", c.str("note"))
                    put("source", c.str("source"))
                    put("editedAt", c.nullableLong("edited_at") ?: JSONObject.NULL)
                    put("updatedAt", c.long("updated_at"))
                    put("deletedAt", c.nullableLong("deleted_at") ?: JSONObject.NULL)
                })
            }
        }
        return rows
    }

    private fun exportTasks(db: SQLiteDatabase): JSONArray {
        val rows = JSONArray()
        db.rawQuery(
            "SELECT * FROM tasks ORDER BY updated_at ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rows.put(JSONObject().apply {
                    put("syncId", c.str("sync_id"))
                    put("title", c.str("title"))
                    put("estimatePomodoros", c.int("estimate_pomodoros"))
                    put("tag", c.str("tag"))
                    put("dueDate", c.nullableString("due_date") ?: JSONObject.NULL)
                    put("completedAt", c.nullableLong("completed_at") ?: JSONObject.NULL)
                    put("createdAt", c.long("created_at"))
                    put("updatedAt", c.long("updated_at"))
                    put("deletedAt", c.nullableLong("deleted_at") ?: JSONObject.NULL)
                })
            }
        }
        return rows
    }

    private fun exportPresets(db: SQLiteDatabase): JSONArray {
        val rows = JSONArray()
        db.rawQuery(
            "SELECT * FROM presets ORDER BY updated_at ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rows.put(JSONObject().apply {
                    put("syncId", c.str("sync_id"))
                    put("name", c.str("name"))
                    put("focusMin", c.int("focus_min"))
                    put("shortBreakMin", c.int("short_break_min"))
                    put("longBreakMin", c.int("long_break_min"))
                    put("longBreakEvery", c.int("long_break_every"))
                    put("autoStartBreak", c.int("auto_start_break") == 1)
                    put("autoStartFocus", c.int("auto_start_focus") == 1)
                    put("sound", c.int("sound") == 1)
                    put("isDefault", c.int("is_default") == 1)
                    put("sortOrder", c.int("sort_order"))
                    put("updatedAt", c.long("updated_at"))
                    put("deletedAt", c.nullableLong("deleted_at") ?: JSONObject.NULL)
                })
            }
        }
        return rows
    }

    private fun exportHabits(db: SQLiteDatabase): JSONArray {
        val rows = JSONArray()
        db.rawQuery(
            "SELECT * FROM habits ORDER BY updated_at ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rows.put(JSONObject().apply {
                    put("syncId", c.str("sync_id"))
                    put("name", c.str("name"))
                    put("icon", c.str("icon"))
                    put("color", c.str("color"))
                    put("type", c.str("type"))
                    put("targetSeconds", c.int("target_seconds"))
                    put("targetCount", c.int("target_count"))
                    put("unit", c.str("unit"))
                    put("weekdaysMask", c.int("weekdays_mask"))
                    put("reminderSlot", c.str("reminder_slot"))
                    put("reminderEnabled", c.int("reminder_enabled") == 1)
                    put("reminderMode", c.str("reminder_mode"))
                    put("reminderMinutes", c.int("reminder_minutes"))
                    put("iconType", c.str("icon_type"))
                    put("note", c.str("note"))
                    put("sortOrder", c.int("sort_order"))
                    put("archivedAt", c.nullableLong("archived_at") ?: JSONObject.NULL)
                    put("createdAt", c.long("created_at"))
                    put("updatedAt", c.long("updated_at"))
                    put("deletedAt", c.nullableLong("deleted_at") ?: JSONObject.NULL)
                })
            }
        }
        return rows
    }

    private fun exportSettings(db: SQLiteDatabase): JSONArray {
        val rows = JSONArray()
        db.rawQuery(
            "SELECT key, value, updated_at FROM sync_settings " +
                "WHERE deleted_at IS NULL",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rows.put(JSONObject().apply {
                    put("key", c.getString(0))
                    put("value", c.getString(1))
                    put("updatedAt", c.getLong(2))
                })
            }
        }
        return rows
    }

    private fun taskValues(o: JSONObject, syncId: String): ContentValues = ContentValues().apply {
        put("sync_id", syncId)
        put("title", stringOrEmpty(o, "title"))
        put("estimate_pomodoros", o.optInt("estimatePomodoros", 1))
        put("tag", stringOrEmpty(o, "tag"))
        put("due_date", nullableString(o, "dueDate"))
        put("completed_at", nullableLong(o, "completedAt"))
        put("created_at", o.optLong("createdAt", System.currentTimeMillis()))
        put("updated_at", o.optLong("updatedAt", 0L))
        putNullable("deleted_at", nullableLong(o, "deletedAt"))
    }

    private fun presetValues(o: JSONObject, syncId: String): ContentValues = ContentValues().apply {
        put("sync_id", syncId)
        put("name", stringOrEmpty(o, "name").ifBlank { "同步节奏" })
        put("focus_min", o.optInt("focusMin", 25))
        put("short_break_min", o.optInt("shortBreakMin", 5))
        put("long_break_min", o.optInt("longBreakMin", 15))
        put("long_break_every", o.optInt("longBreakEvery", 4))
        put("auto_start_break", if (o.optBoolean("autoStartBreak", true)) 1 else 0)
        put("auto_start_focus", if (o.optBoolean("autoStartFocus", false)) 1 else 0)
        put("sound", if (o.optBoolean("sound", true)) 1 else 0)
        put("is_default", if (o.optBoolean("isDefault", false)) 1 else 0)
        put("sort_order", o.optInt("sortOrder", 0))
        put("updated_at", o.optLong("updatedAt", 0L))
        putNullable("deleted_at", nullableLong(o, "deletedAt"))
    }

    private fun habitValues(
        o: JSONObject,
        syncId: String
    ): ContentValues = ContentValues().apply {
        put("sync_id", syncId)
        put("name", stringOrEmpty(o, "name").ifBlank { "同步习惯" })
        put("icon", stringOrEmpty(o, "icon").ifBlank { "book" })
        put("color", stringOrEmpty(o, "color").ifBlank { "#96592F" })
        put("type", o.optString("type", HabitType.TIMED.name))
        put("target_seconds", o.optInt("targetSeconds", 0))
        put("target_count", o.optInt("targetCount", 0))
        put("unit", stringOrEmpty(o, "unit"))
        put("weekdays_mask", o.optInt("weekdaysMask", 127))
        put("reminder_slot", o.optString("reminderSlot", HabitReminderSlot.NONE.name))
        put("reminder_enabled", if (o.optBoolean("reminderEnabled", true)) 1 else 0)
        put("reminder_mode", o.optString("reminderMode", HabitReminderMode.SLOT.name))
        put("reminder_minutes", o.optInt("reminderMinutes", -1))
        put("icon_type", o.optString("iconType", HabitIconType.BUILTIN.name))
        put("note", stringOrEmpty(o, "note"))
        put("sort_order", o.optInt("sortOrder", 0))
        put("archived_at", nullableLong(o, "archivedAt"))
        put("created_at", o.optLong("createdAt", System.currentTimeMillis()))
        put("updated_at", o.optLong("updatedAt", 0L))
        putNullable("deleted_at", nullableLong(o, "deletedAt"))

    }

    private fun sessionValues(
        o: JSONObject,
        syncId: String,
        taskIds: Map<String, Long>,
        presetIds: Map<String, Long>,
        habitIds: Map<String, Long>
    ): ContentValues = ContentValues().apply {
        put("sync_id", syncId)
        put("mode", o.optString("mode", SessionMode.FOCUS.name))
        put("status", o.optString("status", SessionStatus.COMPLETED.name))
        put("started_at", o.optLong("startedAt", 0L))
        put("ended_at", nullableLong(o, "endedAt"))
        put("planned_seconds", o.optInt("plannedSeconds", 0))
        put("focused_seconds", o.optInt("focusedSeconds", 0))
        put("paused_seconds", o.optInt("pausedSeconds", 0))
        put(
            "preset_id",
            nullableString(o, "presetSyncId")?.let { presetIds[it] }
        )
        put(
            "task_id",
            nullableString(o, "taskSyncId")?.let { taskIds[it] }
        )
        put(
            "habit_id",
            nullableString(o, "habitSyncId")?.let { habitIds[it] }
        )
        put("task_title", stringOrEmpty(o, "taskTitle"))
        put("tag", stringOrEmpty(o, "tag"))
        put("mood", nullableLong(o, "mood"))
        put("note", stringOrEmpty(o, "note"))
        put("source", o.optString("source", "timer"))
        put("edited_at", nullableLong(o, "editedAt"))
        put("updated_at", o.optLong("updatedAt", 0L))
        putNullable("deleted_at", nullableLong(o, "deletedAt"))
    }

    private fun idMap(db: SQLiteDatabase, table: String): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        db.rawQuery("SELECT sync_id, id FROM $table WHERE sync_id <> ''", null).use { c ->
            while (c.moveToNext()) result[c.getString(0)] = c.getLong(1)
        }
        return result
    }

    private fun nullableLong(o: JSONObject, key: String): Long? =
        if (o.isNull(key)) null else o.optLong(key)

    private fun nullableString(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.optString(key, "").ifBlank { null }

    private fun stringOrEmpty(o: JSONObject, key: String): String =
        if (o.isNull(key)) "" else o.optString(key, "")

    private fun ContentValues.putNullable(key: String, value: Long?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun Cursor.str(name: String): String = getString(getColumnIndexOrThrow(name))

    private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))

    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))

    private fun Cursor.nullableLong(name: String): Long? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getLong(index)
    }

    private fun Cursor.nullableString(name: String): String? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getString(index)
    }

}
