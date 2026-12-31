package com.potato.desktop

import com.potato.sync.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
fun Book.pref(key: String) = get("settings",key)?.data?.str("value") ?: settingDefaults.getValue(key)
fun Book.setPref(key: String, value: String) = write("settings", key, obj("key" to key,"value" to value))
fun Book.addTask(title: String, tag: String = "", estimate: Int = 1) =
    write("tasks",uid(),obj("title" to title.trim(), "estimatePomodoros" to estimate, "tag" to tag,
        "dueDate" to null, "completedAt" to null,"createdAt" to System.currentTimeMillis(),"deletedAt" to null))
fun Book.addHabit(name: String, count: Boolean, target: Int, unit: String = "次"): Row =
    write("habits",uid(),obj("name" to name,"type" to if (count) "COUNT" else "TIMED",
        "targetCount" to if (count) target else 0,"targetSeconds" to if (count) 0 else target * 60,
        "icon" to "book","iconType" to "BUILTIN","color" to "#96592F","unit" to unit,
        "weekdaysMask" to 127,"reminderSlot" to "NONE","reminderEnabled" to false,"reminderMode" to "SLOT",
        "reminderMinutes" to -1,"note" to "","sortOrder" to live("habits").size,"archivedAt" to null,
        "createdAt" to System.currentTimeMillis(),"deletedAt" to null))
fun Book.log(habit: String, action: String, count: Int = 0, seconds: Int = 0, date: LocalDate = LocalDate.now(),
             eventId: String = uid()) {
    val h = get("habits",habit) ?: return
    val delta = if (count == 0) 0 else {
        val old = progress(h,date.toString()).count
        (old + count).coerceIn(0,9999) - old
    }
    if (count != 0 && delta == 0) return
    write("events",eventId,obj("habitSyncId" to habit,"action" to action,"count" to delta,
        "seconds" to seconds,"date" to date.toString()))
}
fun Book.activeHabits() = live("habits").filter { it.data.isNull("archivedAt") }
    .sortedBy { it.data.optInt("sortOrder") }
fun Row.scheduled(date: LocalDate) = data.optInt("weekdaysMask",127) and (1 shl (date.dayOfWeek.value - 1)) != 0
fun Row.title() = data.str("name").ifEmpty { data.str("title").ifEmpty { data.str("taskTitle").ifEmpty { "自由专注" } } }

class Store(val dir: File) : AutoCloseable {
    private val sql = DriverManager.getConnection("jdbc:sqlite:" + File(dir.apply { mkdirs() },"potato.db").absolutePath)
    val state: MutableStateFlow<Book>
    init {
        sql.createStatement().use {
            it.execute("PRAGMA busy_timeout=5000")
            it.execute("CREATE TABLE IF NOT EXISTS records(identity TEXT PRIMARY KEY, seq INTEGER UNIQUE, body TEXT NOT NULL)")
            it.execute("CREATE TABLE IF NOT EXISTS local(k TEXT PRIMARY KEY, v TEXT NOT NULL)")
        }
        if (value("device").isEmpty()) set("device",uid())
        if (value("epoch").isEmpty()) set("epoch",uid())
        state = MutableStateFlow(load())
    }
    @Synchronized fun value(k: String): String = sql.prepareStatement("SELECT v FROM local WHERE k=?").use {
        it.setString(1,k)
        it.executeQuery().use { r -> if (r.next()) r.getString(1) else "" }
    }
    @Synchronized fun set(k: String, v: String) {
        sql.prepareStatement("INSERT OR REPLACE INTO local VALUES (?,?)").use {
            it.setString(1,k); it.setString(2,v); it.executeUpdate()
        }
    }
    private fun load(): Book {
        val b = Book(value("device"))
        sql.createStatement().use { stmt ->
            stmt.executeQuery("SELECT seq,body FROM records ORDER BY seq").use {
                while (it.next()) b.load(it.getLong(1),Row.read(JSONObject(it.getString(2))))
            }
        }
        return b
    }

    /** All desktop changes, including timer settlement, commit before publishing a new UI state. */
    @Synchronized fun <T> edit(action: Book.() -> T): T {
        val old = state.value
        val b = Book(old.device)
        old.delta(0).forEach { b.load(old.sequence(it),it) }
        sql.autoCommit = false
        try {
            val result = b.action()
            sql.prepareStatement("INSERT OR REPLACE INTO records VALUES (?,?,?)").use { st ->
                b.delta(old.cursor).forEach { row ->
                    st.setString(1,row.key); st.setLong(2,b.sequence(row))
                    st.setString(3,row.encode().toString()); st.addBatch()
                }
                st.executeBatch()
            }
            sql.commit()
            if (b.cursor != old.cursor) state.value = b
            return result
        } catch (e: Throwable) {
            sql.rollback()
            throw e
        } finally { sql.autoCommit = true }
    }
    fun exchange(request: JSONObject) = edit {
        val epoch = value("epoch")
        val full = request.getBoolean("full")
        val after = if (full) 0L else request.getLong("after")
        check(full || request.str("remoteEpoch") == epoch && value("peerEpoch") == request.str("epoch") &&
            after in 0..cursor)
        val applied = receive(request)
        set("peerEpoch",request.getString("epoch"))
        batch(after).put("epoch",epoch).put("applied",applied)
    }
    override fun close() = sql.close()
}

data class Clock(val json: JSONObject) {
    val mode = json.str("mode")
    val active = mode.isNotEmpty()
    val paused = json.optLong("pause") > 0
    val plan = json.optInt("planned")
    val started = json.optLong("started")
    val rest = mode.endsWith("BREAK")
    fun elapsed(now: Long) = ((if (paused) json.getLong("pause") else now) - started -
        json.optLong("pausedMs")).coerceAtLeast(0) / 1000
    fun display(now: Long): Long = if (plan == 0) elapsed(now) else (plan - elapsed(now)).coerceAtLeast(0)
}

class Timer(private val store: Store) {
    val state = MutableStateFlow(Clock(JSONObject(store.value("clock").ifEmpty { "{}" })))
    private fun save(o: JSONObject) {
        store.set("clock",o.toString())
        state.value = Clock(o)
    }
    fun start(mode: String, seconds: Int, task: Row?, habit: Row?, preset: Row?, now: Long = System.currentTimeMillis()) {
        if (state.value.active) return
        save(obj("id" to uid(),"mode" to mode,"planned" to seconds,"started" to now,
            "task" to task?.id,"title" to (habit ?: task)?.title().orEmpty(),"tag" to task?.data?.str("tag").orEmpty(),
            "habit" to habit?.id,"preset" to preset?.id))
    }
    fun toggle(now: Long = System.currentTimeMillis()) {
        val s = state.value
        if (!s.active) return
        val o = s.json.copyObject()
        if (s.paused) o.put("pausedMs",o.optLong("pausedMs") + now - o.getLong("pause")).put("pause",0)
        else o.put("pause",now)
        save(o)
    }
    fun finish(now: Long = System.currentTimeMillis(), due: Boolean = false) {
        val s = state.value
        if (!s.active) return
        val o = s.json
        val seconds = if (due) s.plan else s.elapsed(now).toInt().coerceAtMost(if (s.plan > 0) s.plan else Int.MAX_VALUE)
        val next = store.edit {
            val id = o.getString("id")
            val pausedMs = o.optLong("pausedMs") + if (s.paused) (now - o.optLong("pause")) else 0L
            val preset = get("presets",o.str("preset"))?.data
            val ended = if (due) s.started + s.plan * 1000L + pausedMs else now
            if (seconds > 0) {
                write("sessions",id,obj("mode" to s.mode,"status" to if (s.plan == 0 || seconds >= s.plan) "COMPLETED" else "PARTIAL",
                    "startedAt" to s.started,"endedAt" to ended,"plannedSeconds" to s.plan,"focusedSeconds" to seconds,
                    "pausedSeconds" to pausedMs / 1000,"taskTitle" to o.str("title"),"tag" to o.str("tag"),
                    "habitSyncId" to o.opt("habit"),"taskSyncId" to o.opt("task"),"presetSyncId" to o.opt("preset"),
                    "mood" to null,"note" to "","source" to "timer","editedAt" to null,"deletedAt" to null))
                if (s.mode == "HABIT") log(o.str("habit"),"TIME",seconds = seconds,date = day(s.started), eventId = "timer:$id")
            }
            val next = if (due && s.mode == "FOCUS") {
                val rounds = (store.value("rounds").toIntOrNull() ?: 0) + 1
                store.set("rounds",rounds.toString())
                if (preset?.optBoolean("autoStartBreak",true) == false) JSONObject() else {
                    val long = rounds % (preset?.optInt("longBreakEvery",4) ?: 4) == 0
                    val minutes = if (long) preset?.optInt("longBreakMin",15) ?: 15 else preset?.optInt("shortBreakMin",5) ?: 5
                    obj("id" to uid(),"started" to now,"mode" to if (long) "LONG_BREAK" else "SHORT_BREAK",
                        "planned" to minutes * 60,"preset" to o.opt("preset"),"title" to "休息")
                }
            } else if (due && s.rest && preset?.optBoolean("autoStartFocus") == true) {
                obj("id" to uid(),"started" to now,"mode" to "FOCUS","planned" to preset.getInt("focusMin") * 60,
                    "preset" to o.opt("preset"))
            } else JSONObject()
            store.set("clock",next.toString())
            next
        }
        state.value = Clock(next)
    }
}
