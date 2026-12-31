package com.potato.focus.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

class PotatoDatabase(context: Context, name: String? = "potato.db") : SQLiteOpenHelper(
    context,
    name,
    null,
    DATABASE_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sessions (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              mode TEXT NOT NULL,
              status TEXT NOT NULL,
              started_at INTEGER NOT NULL,
              ended_at INTEGER,
              planned_seconds INTEGER NOT NULL DEFAULT 0,
              focused_seconds INTEGER NOT NULL DEFAULT 0,
              paused_seconds INTEGER NOT NULL DEFAULT 0,
              preset_id INTEGER,
              task_id INTEGER,
              habit_id INTEGER,
              task_title TEXT NOT NULL DEFAULT '',
              tag TEXT NOT NULL DEFAULT '',
              mood INTEGER,
              note TEXT NOT NULL DEFAULT '',
              source TEXT NOT NULL DEFAULT 'timer',
              edited_at INTEGER,
              sync_id TEXT NOT NULL DEFAULT '',
              updated_at INTEGER NOT NULL DEFAULT 0,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_sessions_started ON sessions(started_at)")
        db.execSQL("CREATE UNIQUE INDEX idx_sessions_sync_id ON sessions(sync_id)")

        db.execSQL(
            """
            CREATE TABLE tasks (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              title TEXT NOT NULL,
              estimate_pomodoros INTEGER NOT NULL DEFAULT 1,
              tag TEXT NOT NULL DEFAULT '',
              due_date TEXT,
              completed_at INTEGER,
              created_at INTEGER NOT NULL,
              sync_id TEXT NOT NULL DEFAULT '',
              updated_at INTEGER NOT NULL DEFAULT 0,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_tasks_sync_id ON tasks(sync_id)")

        db.execSQL(
            """
            CREATE TABLE presets (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              name TEXT NOT NULL,
              focus_min INTEGER NOT NULL,
              short_break_min INTEGER NOT NULL,
              long_break_min INTEGER NOT NULL,
              long_break_every INTEGER NOT NULL,
              auto_start_break INTEGER NOT NULL DEFAULT 1,
              auto_start_focus INTEGER NOT NULL DEFAULT 0,
              sound INTEGER NOT NULL DEFAULT 1,
              is_default INTEGER NOT NULL DEFAULT 0,
              sort_order INTEGER NOT NULL DEFAULT 0,
              sync_id TEXT NOT NULL DEFAULT '',
              updated_at INTEGER NOT NULL DEFAULT 0,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_presets_sync_id ON presets(sync_id)")

        db.execSQL(
            """
            CREATE TABLE settings (
              key TEXT PRIMARY KEY,
              value TEXT NOT NULL
            )
            """.trimIndent()
        )

        createHabitTables(db)
        createSyncTables(db)
        Journal.create(db)
        seedPresets(db)
    }

    private fun createHabitTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE habits (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              name TEXT NOT NULL,
              icon TEXT NOT NULL DEFAULT '',
              color TEXT NOT NULL DEFAULT '',
              type TEXT NOT NULL,
              target_seconds INTEGER NOT NULL DEFAULT 0,
              target_count INTEGER NOT NULL DEFAULT 0,
              unit TEXT NOT NULL DEFAULT '',
              weekdays_mask INTEGER NOT NULL DEFAULT 127,
              reminder_slot TEXT NOT NULL DEFAULT 'NONE',
              reminder_enabled INTEGER NOT NULL DEFAULT 1,
              reminder_mode TEXT NOT NULL DEFAULT 'SLOT',
              reminder_minutes INTEGER NOT NULL DEFAULT -1,
              sound_key TEXT NOT NULL DEFAULT '',
              icon_type TEXT NOT NULL DEFAULT 'EMOJI',
              icon_image_path TEXT NOT NULL DEFAULT '',
              note TEXT NOT NULL DEFAULT '',
              sort_order INTEGER NOT NULL DEFAULT 0,
              archived_at INTEGER,
              created_at INTEGER NOT NULL,
              sync_id TEXT NOT NULL DEFAULT '',
              updated_at INTEGER NOT NULL DEFAULT 0,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_habits_sync_id ON habits(sync_id)")
        db.execSQL(
            """
            CREATE TABLE habit_logs (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              habit_id INTEGER NOT NULL,
              date TEXT NOT NULL,
              status TEXT NOT NULL,
              focused_seconds INTEGER NOT NULL DEFAULT 0,
              count_value INTEGER NOT NULL DEFAULT 0,
              source TEXT NOT NULL DEFAULT 'timer',
              completed_at INTEGER,
              note TEXT NOT NULL DEFAULT '',
              sync_id TEXT NOT NULL DEFAULT '',
              updated_at INTEGER NOT NULL DEFAULT 0,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_habit_log_date ON habit_logs(habit_id, date)")
        db.execSQL("CREATE UNIQUE INDEX idx_habit_logs_sync_id ON habit_logs(sync_id)")
    }

    private fun createSyncTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_settings (
              key TEXT PRIMARY KEY,
              value TEXT NOT NULL,
              updated_at INTEGER NOT NULL,
              deleted_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_peers (
              device_id TEXT PRIMARY KEY,
              device_name TEXT NOT NULL,
              token_hash TEXT NOT NULL,
              certificate_fingerprint TEXT NOT NULL,
              last_sync_at INTEGER,
              last_cursor INTEGER,
              created_at INTEGER NOT NULL,
              revoked_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_meta (
              key TEXT PRIMARY KEY,
              value TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun seedPresets(db: SQLiteDatabase) {
        val presets = listOf(
            arrayOf("经典 25/5", 25, 5, 15, 4, 1, 0, 1, 1, 0),
            arrayOf("深工作 50/10", 50, 10, 30, 3, 1, 0, 1, 0, 1),
            arrayOf("轻量 15/3", 15, 3, 10, 4, 1, 0, 1, 0, 2)
        )
        presets.forEach { row ->
            val values = ContentValues().apply {
                put("name", row[0] as String)
                put("focus_min", row[1] as Int)
                put("short_break_min", row[2] as Int)
                put("long_break_min", row[3] as Int)
                put("long_break_every", row[4] as Int)
                put("auto_start_break", row[5] as Int)
                put("auto_start_focus", row[6] as Int)
                put("sound", row[7] as Int)
                put("is_default", row[8] as Int)
                put("sort_order", row[9] as Int)
                put("sync_id", UUID.randomUUID().toString())
                put("updated_at", System.currentTimeMillis())
            }
            db.insert("presets", null, values)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN habit_id INTEGER")
            createHabitTables(db)
        }
        if (oldVersion == 2) {
            db.execSQL("ALTER TABLE habits ADD COLUMN reminder_mode TEXT NOT NULL DEFAULT 'SLOT'")
            db.execSQL("ALTER TABLE habits ADD COLUMN reminder_minutes INTEGER NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE habits ADD COLUMN sound_key TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE habits ADD COLUMN icon_type TEXT NOT NULL DEFAULT 'EMOJI'")
            db.execSQL("ALTER TABLE habits ADD COLUMN icon_image_path TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 4) {
            upgradeToV4(db, oldVersion < 2)
        }
        if (oldVersion < 5) Journal.create(db)
    }

    private fun upgradeToV4(db: SQLiteDatabase, freshHabits: Boolean) {
        listOf("sessions", "tasks", "presets", "habits", "habit_logs").forEach { table ->
            if (freshHabits && table.startsWith("habit")) return@forEach
            db.execSQL("ALTER TABLE $table ADD COLUMN sync_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $table ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $table ADD COLUMN deleted_at INTEGER")
        }
        db.execSQL(
            "UPDATE sessions SET sync_id = lower(hex(randomblob(16))), " +
                "updated_at = COALESCE(ended_at, started_at) WHERE sync_id = ''"
        )
        db.execSQL(
            "UPDATE tasks SET sync_id = lower(hex(randomblob(16))), " +
                "updated_at = COALESCE(completed_at, created_at) WHERE sync_id = ''"
        )
        db.execSQL(
            "UPDATE presets SET sync_id = lower(hex(randomblob(16))), " +
                "updated_at = CAST(strftime('%s','now') AS INTEGER) * 1000 WHERE sync_id = ''"
        )
        db.execSQL(
            "UPDATE habits SET sync_id = lower(hex(randomblob(16))), " +
                "updated_at = created_at WHERE sync_id = ''"
        )
        db.execSQL(
            "UPDATE habit_logs SET sync_id = lower(hex(randomblob(16))), " +
                "updated_at = COALESCE(completed_at, CAST(strftime('%s','now') AS INTEGER) * 1000) " +
                "WHERE sync_id = ''"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_sessions_sync_id ON sessions(sync_id)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tasks_sync_id ON tasks(sync_id)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_presets_sync_id ON presets(sync_id)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_habits_sync_id ON habits(sync_id)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_habit_logs_sync_id ON habit_logs(sync_id)")
        createSyncTables(db)
    }

    companion object {
        const val DATABASE_VERSION = 5
    }
}

class SessionDao(private val helper: PotatoDatabase) {

    fun insertRunning(
        mode: SessionMode,
        plannedSeconds: Int,
        presetId: Long?,
        task: TaskItem?,
        startedAt: Long,
        habitId: Long? = null
    ): Long = insertRunningRaw(
        mode = mode,
        plannedSeconds = plannedSeconds,
        presetId = presetId,
        taskId = task?.id,
        habitId = habitId,
        taskTitle = task?.title.orEmpty(),
        tag = task?.tag.orEmpty(),
        startedAt = startedAt
    )

    fun insertRunningRaw(
        mode: SessionMode,
        plannedSeconds: Int,
        presetId: Long?,
        taskId: Long?,
        taskTitle: String,
        tag: String,
        startedAt: Long,
        habitId: Long? = null
    ): Long {
        val values = ContentValues().apply {
            put("mode", mode.name)
            put("status", SessionStatus.RUNNING.name)
            put("started_at", startedAt)
            put("planned_seconds", plannedSeconds)
            put("preset_id", presetId)
            put("task_id", taskId)
            put("habit_id", habitId)
            put("task_title", taskTitle)
            put("tag", tag)
            put("source", "timer")
            put("sync_id", UUID.randomUUID().toString())
            put("updated_at", System.currentTimeMillis())
        }
        return helper.writableDatabase.insert("sessions", null, values)
    }

    fun updateProgress(id: Long, focusedSeconds: Int, pausedSeconds: Int) {
        val values = ContentValues().apply {
            put("focused_seconds", focusedSeconds)
            put("paused_seconds", pausedSeconds)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update("sessions", values, "id = ?", arrayOf(id.toString()))
    }

    fun finish(
        id: Long,
        status: SessionStatus,
        endedAt: Long,
        focusedSeconds: Int,
        pausedSeconds: Int,
        mood: Int? = null,
        note: String = ""
    ) {
        val values = ContentValues().apply {
            put("status", status.name)
            put("ended_at", endedAt)
            put("focused_seconds", focusedSeconds)
            put("paused_seconds", pausedSeconds)
            put("mood", mood)
            put("note", note)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update("sessions", values, "id = ?", arrayOf(id.toString()))
    }

    fun updateSession(session: FocusSession) {
        val values = ContentValues().apply {
            put("mode", session.mode.name)
            put("status", session.status.name)
            put("started_at", session.startedAt)
            put("ended_at", session.endedAt)
            put("planned_seconds", session.plannedSeconds)
            put("focused_seconds", session.focusedSeconds)
            put("paused_seconds", session.pausedSeconds)
            put("task_id", session.taskId)
            put("habit_id", session.habitId)
            put("task_title", session.taskTitle)
            put("tag", session.tag)
            put("mood", session.mood)
            put("note", session.note)
            put("edited_at", System.currentTimeMillis())
            put("updated_at", System.currentTimeMillis())
            if (session.syncId.isNotBlank()) put("sync_id", session.syncId)
        }
        helper.writableDatabase.update("sessions", values, "id = ?", arrayOf(session.id.toString()))
    }

    fun sessionsSince(startMillis: Long): List<FocusSession> =
        adjusted(query("started_at >= ?", arrayOf(startMillis.toString()), "started_at DESC"))

    fun allSessions(): List<FocusSession> =
        adjusted(query(null, null, "started_at DESC"))

    private fun adjusted(sessions: List<FocusSession>): List<FocusSession> {
        val deductions = mutableMapOf<String, Int>()
        helper.readableDatabase.rawQuery("SELECT id, seconds FROM sync_deductions", null).use {
            while (it.moveToNext()) deductions[it.getString(0)] = it.getInt(1)
        }
        return sessions.map { s ->
            deductions[s.syncId]?.let { s.copy(focusedSeconds = (s.focusedSeconds - it).coerceAtLeast(0)) } ?: s
        }
    }

    fun allSessionsIncludingDeleted(): List<FocusSession> =
        query(null, null, "started_at DESC", includeDeleted = true)

    fun recent(limit: Int): List<FocusSession> =
        query(null, null, "started_at DESC", limit)

    fun deleteSession(id: Long) {
        val now = System.currentTimeMillis()
        helper.writableDatabase.update(
            "sessions",
            ContentValues().apply {
                put("deleted_at", now)
                put("updated_at", now)
            },
            "id = ? AND deleted_at IS NULL",
            arrayOf(id.toString())
        )
    }

    fun clearAll() {
        val now = System.currentTimeMillis()
        helper.writableDatabase.update(
            "sessions",
            ContentValues().apply {
                put("deleted_at", now)
                put("updated_at", now)
            },
            "deleted_at IS NULL",
            null
        )
    }

    private fun query(
        selection: String?,
        args: Array<String>?,
        orderBy: String,
        limit: Int? = null,
        includeDeleted: Boolean = false
    ): List<FocusSession> {
        val where = when {
            includeDeleted -> selection
            selection == null -> "deleted_at IS NULL"
            else -> "($selection) AND deleted_at IS NULL"
        }
        val rows = mutableListOf<FocusSession>()
        val cursor = helper.readableDatabase.query(
            "sessions",
            null,
            where,
            args,
            null,
            null,
            orderBy,
            limit?.toString()
        )
        cursor.use {
            while (it.moveToNext()) rows += it.toSession()
        }
        return rows
    }

    private fun Cursor.toSession() = FocusSession(
        id = getLong(getColumnIndexOrThrow("id")),
        mode = runCatching {
            SessionMode.valueOf(getString(getColumnIndexOrThrow("mode")))
        }.getOrDefault(SessionMode.FOCUS),
        status = runCatching {
            SessionStatus.valueOf(getString(getColumnIndexOrThrow("status")))
        }.getOrDefault(SessionStatus.COMPLETED),
        startedAt = getLong(getColumnIndexOrThrow("started_at")),
        endedAt = getLongOrNull("ended_at"),
        plannedSeconds = getInt(getColumnIndexOrThrow("planned_seconds")),
        focusedSeconds = getInt(getColumnIndexOrThrow("focused_seconds")),
        pausedSeconds = getInt(getColumnIndexOrThrow("paused_seconds")),
        presetId = getLongOrNull("preset_id"),
        taskId = getLongOrNull("task_id"),
        habitId = getLongOrNull("habit_id"),
        taskTitle = getString(getColumnIndexOrThrow("task_title")),
        tag = getString(getColumnIndexOrThrow("tag")),
        mood = getIntOrNull("mood"),
        note = getString(getColumnIndexOrThrow("note")),
        source = getString(getColumnIndexOrThrow("source")),
        editedAt = getLongOrNull("edited_at"),
        syncId = getString(getColumnIndexOrThrow("sync_id")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at")),
        deletedAt = getLongOrNull("deleted_at")
    )

    private fun Cursor.getLongOrNull(name: String): Long? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getLong(index)
    }

    private fun Cursor.getIntOrNull(name: String): Int? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getInt(index)
    }
}

class TaskDao(private val helper: PotatoDatabase) {

    fun activeTasks(): List<TaskItem> =
        query("completed_at IS NULL", null, "created_at DESC")

    fun allTasks(): List<TaskItem> =
        query(null, null, "created_at DESC")

    fun allTasksIncludingDeleted(): List<TaskItem> =
        query(null, null, "created_at DESC", includeDeleted = true)

    fun add(title: String, estimate: Int, tag: String): Long {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", title.trim())
            put("estimate_pomodoros", estimate.coerceIn(1, 20))
            put("tag", tag)
            put("created_at", now)
            put("sync_id", UUID.randomUUID().toString())
            put("updated_at", now)
        }
        return helper.writableDatabase.insert("tasks", null, values)
    }

    /** Only update edited columns. A concurrently synced change to another field survives. */
    fun edit(original: TaskItem, title: String, tag: String, estimate: Int): Boolean {
        require(title.isNotBlank() && estimate in 1..20)
        val values = ContentValues()
        val match = mutableListOf("sync_id = ?", "deleted_at IS NULL")
        val args = mutableListOf(original.syncId)
        fun field(name: String, before: String, after: String) {
            if (before == after) return
            values.put(name, after)
            match += "$name IN (?, ?)"
            args.add(before)
            args.add(after)
        }
        field("title", original.title, title.trim())
        field("tag", original.tag, tag.trim())
        field("estimate_pomodoros", original.estimatePomodoros.toString(), estimate.toString())
        if (values.size() == 0) return true
        values.put("updated_at", System.currentTimeMillis())
        return helper.writableDatabase.update("tasks", values, match.joinToString(" AND "), args.toTypedArray()) == 1
    }

    fun toggleCompleted(original: TaskItem): Boolean {
        val now = System.currentTimeMillis()
        val old = original.completedAt
        val filter = if (old == null) "completed_at IS NULL" else "completed_at = ?"
        val args = if (old == null) arrayOf(original.syncId) else arrayOf(original.syncId,old.toString())
        return helper.writableDatabase.update("tasks", ContentValues().apply {
            if (old == null) put("completed_at", now) else putNull("completed_at")
            put("updated_at", now)
        }, "sync_id = ? AND deleted_at IS NULL AND $filter", args) == 1
    }

    fun setCompleted(id: Long, completed: Boolean) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("completed_at", if (completed) now else null)
            put("updated_at", now)
        }
        helper.writableDatabase.update("tasks", values, "id = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        val now = System.currentTimeMillis()
        helper.writableDatabase.update(
            "tasks",
            ContentValues().apply {
                put("deleted_at", now)
                put("updated_at", now)
            },
            "id = ? AND deleted_at IS NULL",
            arrayOf(id.toString())
        )
    }

    private fun query(
        selection: String?,
        args: Array<String>?,
        orderBy: String,
        includeDeleted: Boolean = false
    ): List<TaskItem> {
        val where = when {
            includeDeleted -> selection
            selection == null -> "deleted_at IS NULL"
            else -> "($selection) AND deleted_at IS NULL"
        }
        val rows = mutableListOf<TaskItem>()
        helper.readableDatabase.query(
            "tasks", null, where, args, null, null, orderBy
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += TaskItem(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                    estimatePomodoros = cursor.getInt(cursor.getColumnIndexOrThrow("estimate_pomodoros")),
                    tag = cursor.getString(cursor.getColumnIndexOrThrow("tag")),
                    dueDate = cursor.getString(cursor.getColumnIndexOrThrow("due_date")),
                    completedAt = if (cursor.isNull(cursor.getColumnIndexOrThrow("completed_at"))) null
                    else cursor.getLong(cursor.getColumnIndexOrThrow("completed_at")),
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                    syncId = cursor.getString(cursor.getColumnIndexOrThrow("sync_id")),
                    updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                    deletedAt = if (cursor.isNull(cursor.getColumnIndexOrThrow("deleted_at"))) null
                    else cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at"))
                )
            }
        }
        return rows
    }
}

class PresetDao(private val helper: PotatoDatabase) {

    fun all(): List<Preset> = query(null, null)

    fun allIncludingDeleted(): List<Preset> = query(null, null, includeDeleted = true)

    fun default(): Preset? = query("is_default = 1", null).firstOrNull() ?: all().firstOrNull()

    fun byId(id: Long): Preset? = query("id = ?", arrayOf(id.toString())).firstOrNull()

    fun insert(preset: Preset): Long {
        val values = preset.toValues(includeId = false, newRecord = true)
        return helper.writableDatabase.insert("presets", null, values)
    }

    fun update(preset: Preset) {
        helper.writableDatabase.update(
            "presets",
            preset.toValues(includeId = false),
            "id = ? AND deleted_at IS NULL",
            arrayOf(preset.id.toString())
        )
    }

    fun delete(id: Long) {
        val now = System.currentTimeMillis()
        helper.writableDatabase.update(
            "presets",
            ContentValues().apply {
                put("deleted_at", now)
                put("updated_at", now)
                put("is_default", 0)
            },
            "id = ? AND deleted_at IS NULL",
            arrayOf(id.toString())
        )
    }

    fun setDefault(id: Long) {
        val now = System.currentTimeMillis()
        helper.writableDatabase.beginTransaction()
        try {
            helper.writableDatabase.execSQL(
                "UPDATE presets SET is_default = 0, updated_at = ? WHERE deleted_at IS NULL",
                arrayOf(now)
            )
            helper.writableDatabase.execSQL(
                "UPDATE presets SET is_default = 1, updated_at = ? WHERE id = ? AND deleted_at IS NULL",
                arrayOf(now, id)
            )
            helper.writableDatabase.setTransactionSuccessful()
        } finally {
            helper.writableDatabase.endTransaction()
        }
    }

    private fun query(
        selection: String?,
        args: Array<String>?,
        includeDeleted: Boolean = false
    ): List<Preset> {
        val where = when {
            includeDeleted -> selection
            selection == null -> "deleted_at IS NULL"
            else -> "($selection) AND deleted_at IS NULL"
        }
        val rows = mutableListOf<Preset>()
        helper.readableDatabase.query(
            "presets", null, where, args, null, null, "sort_order ASC, id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += Preset(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    focusMin = cursor.getInt(cursor.getColumnIndexOrThrow("focus_min")),
                    shortBreakMin = cursor.getInt(cursor.getColumnIndexOrThrow("short_break_min")),
                    longBreakMin = cursor.getInt(cursor.getColumnIndexOrThrow("long_break_min")),
                    longBreakEvery = cursor.getInt(cursor.getColumnIndexOrThrow("long_break_every")),
                    autoStartBreak = cursor.getInt(cursor.getColumnIndexOrThrow("auto_start_break")) == 1,
                    autoStartFocus = cursor.getInt(cursor.getColumnIndexOrThrow("auto_start_focus")) == 1,
                    sound = cursor.getInt(cursor.getColumnIndexOrThrow("sound")) == 1,
                    isDefault = cursor.getInt(cursor.getColumnIndexOrThrow("is_default")) == 1,
                    sortOrder = cursor.getInt(cursor.getColumnIndexOrThrow("sort_order")),
                    syncId = cursor.getString(cursor.getColumnIndexOrThrow("sync_id")),
                    updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                    deletedAt = if (cursor.isNull(cursor.getColumnIndexOrThrow("deleted_at"))) null
                    else cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at"))
                )
            }
        }
        return rows
    }

    private fun Preset.toValues(
        includeId: Boolean,
        newRecord: Boolean = false
    ): ContentValues = ContentValues().apply {
        if (includeId) put("id", id)
        put("name", name)
        put("focus_min", focusMin)
        put("short_break_min", shortBreakMin)
        put("long_break_min", longBreakMin)
        put("long_break_every", longBreakEvery)
        put("auto_start_break", if (autoStartBreak) 1 else 0)
        put("auto_start_focus", if (autoStartFocus) 1 else 0)
        put("sound", if (sound) 1 else 0)
        put("is_default", if (isDefault) 1 else 0)
        put("sort_order", sortOrder)
        put("updated_at", System.currentTimeMillis())
        put("deleted_at", deletedAt)
        if (newRecord) {
            put("sync_id", syncId.ifBlank { UUID.randomUUID().toString() })
        }
    }
}
