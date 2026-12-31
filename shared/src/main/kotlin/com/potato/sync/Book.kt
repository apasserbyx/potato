package com.potato.sync

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

fun uid(): String = UUID.randomUUID().toString()
fun obj(vararg fields: Pair<String, Any?>) = JSONObject().apply {
    fields.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
}
fun JSONObject.str(k: String): String = if (isNull(k)) "" else getString(k)
fun JSONObject.copyObject() = JSONObject(toString())
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
fun JSONObject.fields() = keys().asSequence().toList()
val settingDefaults = mapOf(
    "daily_goal_minutes" to "120", "habit_morning_minutes" to "510",
    "habit_afternoon_minutes" to "840", "habit_evening_minutes" to "1230",
    "habit_morning_enabled" to "true", "habit_afternoon_enabled" to "true",
    "habit_evening_enabled" to "true"
)

data class Row(val kind: String, val id: String, val data: JSONObject, val versions: JSONObject) {
    val key get() = "$kind/$id"
    val deleted get() = !data.isNull("deletedAt")
    val time get() = data.getLong("updatedAt")
    fun encode() = obj("kind" to kind, "id" to id, "data" to data, "versions" to versions)
    fun validate() {
        require(id.length in 1..160 && id.matches(Regex("[a-zA-Z0-9_:-]+")))
        require(time in 0..253402300799999L && versions.length() <= 64 && data.length() <= 64)
        for (field in data.fields()) {
            val value = data.get(field)
            require(value == JSONObject.NULL || value is Number || value is Boolean || value is String && value.length <= 65536)
            if (field != "updatedAt") require(versions.getString(field).length in 1..128)
        }
        require(data.str("syncId") == id)
        when (kind) {
            "settings" -> {
                require(id in settingDefaults && id == data.str("key"))
                val v = data.getString("value")
                when {
                    id.endsWith("_enabled") -> require(v == "true" || v == "false")
                    id == "daily_goal_minutes" -> require(v.toInt() in 15..720)
                    else -> require(v.toInt() in 0..1439)
                }
            }
            "tasks" -> require(data.str("title").isNotBlank())
            "presets" -> require(data.getInt("focusMin") in 1..1440 && data.getInt("longBreakEvery") in 1..100)
            "habits" -> {
                require(data.str("type") in listOf("COUNT","TIMED"))
                require(!data.has("iconImagePath") && !data.has("soundKey"))
            }
            "sessions" -> {
                require(deleted || data.str("status") in listOf("COMPLETED","PARTIAL"))
                require(data.str("mode") in listOf("FOCUS","HABIT","OPEN","LONG_BREAK","SHORT_BREAK"))
                require(data.getInt("focusedSeconds") >= 0)
            }
            "events" -> {
                LocalDate.parse(data.getString("date"))
                require(data.str("habitSyncId").isNotBlank())
                require(data.getInt("count") in -9999..9999 && data.getInt("seconds") >= 0)
                require(data.str("action") in listOf("BASE","COUNT","TIME","DONE","SKIP"))
            }
            "decisions" -> require(data.str("choice") in listOf("keep","union"))
            else -> error("未知数据类型")
        }
    }
    companion object {
        fun read(o: JSONObject) = Row(o.getString("kind"), o.getString("id"),
            o.getJSONObject("data"), o.getJSONObject("versions"))
    }
}

data class Progress(val count: Int, val seconds: Int, val status: String, val completed: Long?, val time: Long)
data class Overlap(val first: Row, val second: Row, val id: String, val seconds: Int)

/** Local order is only a delivery cursor. Field clocks are preserved when forwarding a remote edit. */
class Book(val device: String) {
    private val rows = linkedMapOf<String, Row>()
    private val order = mutableMapOf<String, Long>()
    var cursor = 0L
        private set
    fun load(seq: Long, row: Row) {
        order[row.key] = seq
        rows[row.key] = row
        cursor = maxOf(cursor, seq)
    }
    fun get(kind: String, id: String) = rows["$kind/$id"]
    fun live(kind: String) = rows.values.filter { it.kind == kind && !it.deleted }
    fun delta(since: Long) = rows.values.filter { order.getValue(it.key) > since }
        .sortedBy { order.getValue(it.key) }
    fun sequence(row: Row) = order.getValue(row.key)
    fun summary() = "任务 ${live("tasks").size} · 习惯 ${live("habits").size} · 专注 ${focus().size} · 已删除 ${rows.values.count { it.deleted }}"
    private fun save(row: Row): Row {
        row.validate()
        load(cursor + 1, row)
        return row
    }
    fun write(kind: String, id: String, values: JSONObject, at: Long = System.currentTimeMillis()): Row {
        val old = get(kind, id)
        if (old?.deleted == true) return old
        val data = old?.data?.copyObject() ?: JSONObject()
        val v = old?.versions?.copyObject() ?: JSONObject()
        val time = maxOf(at, (old?.time ?: -1L) + 1)
        val stamp = time.toString().padStart(15, '0') + "-" + device
        val updates = values.copyObject().put("syncId", id)
        var changed = false
        for (field in updates.fields()) {
            if (field == "updatedAt") continue
            if (data.has(field) && data.opt(field) == updates.opt(field)) continue
            data.put(field, updates.get(field))
            v.put(field, stamp)
            changed = true
        }
        if (!changed && old != null) return old
        return save(Row(kind, id, data.put("updatedAt", time), v))
    }
    fun remove(row: Row) = write(row.kind, row.id, obj("deletedAt" to System.currentTimeMillis()))
    fun merge(remote: Row): Row {
        remote.validate()
        val local = rows[remote.key] ?: return save(remote)
        val data = local.data.copyObject()
        val versions = local.versions.copyObject()
        var changed = false
        for (field in remote.data.fields()) {
            if (field == "updatedAt") continue
            val incoming = remote.versions.getString(field)
            val current = versions.str(field)
            // A tombstone for this identity is permanent, even if the other clock is faster.
            if (field == "deletedAt" && local.deleted != remote.deleted) {
                if (local.deleted) continue
            } else if (incoming < current || incoming == current &&
                remote.data.get(field).toString() <= data.opt(field).toString()) continue
            versions.put(field, incoming)
            data.put(field, remote.data.get(field))
            changed = true
        }
        if (!changed) return local
        data.put("updatedAt", maxOf(local.time, remote.time))
        return save(Row(local.kind, local.id, data, versions))
    }
    fun checkLinks() {
        for (r in live("sessions") + live("events")) {
            for ((field, kind) in listOf("habitSyncId" to "habits", "taskSyncId" to "tasks", "presetSyncId" to "presets")) {
                val id = r.data.str(field)
                require(id.isEmpty() || get(kind, id) != null) { "缺少关联数据，请全量核对" }
            }
        }
    }
    fun defaultPreset() = live("presets").maxWithOrNull(compareBy<Row>(
        { it.data.optBoolean("isDefault") }, { it.versions.str("isDefault") }, { it.id }))

    fun progress(habit: Row, date: String, events: List<Row> = live("events")): Progress {
        val list = events.filter { it.data.str("habitSyncId") == habit.id && it.data.str("date") == date }
        val last = list.maxWithOrNull(compareBy<Row>({ it.time }, { it.id }))
        // Concurrent decrements can overdraw a single remaining check-in. Clamp each
        // step in a stable order so the next increment isn't swallowed by hidden debt.
        val count = list.sortedWith(compareBy<Row>({ it.time }, { it.data.str("action") != "BASE" },
            { it.data.getInt("count") < 0 }, { it.id })).fold(0) { n, event ->
            (n + event.data.getInt("count")).coerceIn(0, 9999)
        }
        val seconds = list.sumOf { it.data.getInt("seconds").toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val achieved = if (habit.data.str("type") == "COUNT") count >= habit.data.optInt("targetCount").coerceAtLeast(1)
            else seconds >= habit.data.optInt("targetSeconds").coerceAtLeast(1)
        val manual = list.filter { it.data.str("action") == "DONE" ||
            it.data.str("action") == "BASE" && it.data.str("status") == "COMPLETED" && it.data.str("source") == "manual" }
            .maxOfOrNull { it.time }
        val status = when {
            achieved || manual != null -> "COMPLETED"
            last?.data?.str("action") == "SKIP" || last?.data?.str("status") == "SKIPPED" -> "SKIPPED"
            else -> "PENDING"
        }
        val completed = if (achieved) list.filter { it.data.str("action") != "SKIP" }.maxOfOrNull { it.time } else manual
        return Progress(count, seconds, status, completed, last?.time ?: 0)
    }
    fun focus() = live("sessions").filter { it.data.str("mode") in listOf("OPEN","FOCUS","HABIT") }
    fun overlaps(): List<Overlap> {
        val sorted = focus().sortedWith(compareBy({ it.data.getLong("startedAt") }, { it.id }))
        return buildList {
            for ((index, a) in sorted.withIndex()) {
                val end = a.data.optLong("endedAt")
                for (j in index + 1 until sorted.size) {
                    val b = sorted[j]
                    val start = b.data.getLong("startedAt")
                    if (start >= end) break
                    val seconds = (minOf(end, b.data.optLong("endedAt")) - start) / 1000
                    if (seconds >= 60 && a.versions.str("startedAt").drop(16) != b.versions.str("startedAt").drop(16))
                        add(Overlap(a, b, a.id + ":" + b.id, seconds.toInt()))
                }
            }
        }
    }
    fun pending() = overlaps().filter { get("decisions", it.id) == null }
    fun resolve(o: Overlap, choice: String) {
        val pending = pending().firstOrNull { it.id == o.id } ?: return
        if (pending.first.time != o.first.time || pending.second.time != o.second.time) return
        when (choice) {
            "first", "second" -> {
                val loser = if (choice == "first") o.second else o.first
                remove(loser)
                get("events", "timer:" + loser.id)?.let { remove(it) }
            }
            else -> write("decisions", o.id, obj("choice" to choice))
        }
    }

    // Compute the union of overlapping intervals once per later session, without rewriting raw history.
    fun deductions(): Map<String, Int> = overlaps().filter { get("decisions", it.id)?.data?.str("choice") == "union" }
        .groupBy { it.second.id }.mapValues { (_, pairs) ->
            val limit = pairs.first().second.data.getInt("focusedSeconds")
            minOf(limit, pairs.maxOf { minOf(it.seconds, it.first.data.getInt("focusedSeconds")) })
        }
}
