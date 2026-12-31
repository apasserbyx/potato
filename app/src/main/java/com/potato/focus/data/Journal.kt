package com.potato.focus.data

import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import com.potato.sync.*
import org.json.JSONArray
import org.json.JSONObject

class Journal(private val helper: PotatoDatabase) {
    private val dao = SyncDao(helper)
    private val db get() = helper.writableDatabase

    // SQLite autoincrement supplies a durable local sequence, independent of the wall clock.
    companion object {
        fun create(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE sync_rows(seq INTEGER PRIMARY KEY AUTOINCREMENT, identity TEXT UNIQUE, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE sync_deductions(id TEXT PRIMARY KEY, seconds INTEGER NOT NULL)")
            restore(db, null)
        }

        private fun meta(db: SQLiteDatabase, key: String): String =
            db.rawQuery("SELECT value FROM sync_meta WHERE key=?", arrayOf(key)).use {
                if (it.moveToFirst()) it.getString(0) else ""
            }
        private fun set(db: SQLiteDatabase, key: String, value: String) =
            db.execSQL("INSERT OR REPLACE INTO sync_meta(key,value) VALUES (?,?)", arrayOf(key, value))
        private fun save(db: SQLiteDatabase, row: Row) =
            db.execSQL("INSERT OR REPLACE INTO sync_rows(identity,body) VALUES (?,?)",
                arrayOf(row.key, row.encode().toString()))

        fun backup(db: SQLiteDatabase): JSONArray = JSONArray().also { a ->
            db.rawQuery("SELECT body FROM sync_rows", null).use {
                while (it.moveToNext()) a.put(JSONObject(it.getString(0)))
            }
        }
        fun restore(db: SQLiteDatabase, rows: JSONArray?) {
            db.delete("sync_rows", null, null)
            db.delete("sync_deductions", null, null)
            db.delete("sync_settings", null, null)
            if (meta(db,"device_id").isEmpty()) set(db, "device_id", uid())
            set(db,"epoch",uid())
            reset(db)
            if (rows != null) {
                val book = Book(meta(db,"device_id"))
                for (o in rows.objects()) {
                    val row = Row.read(o)
                    row.validate()
                    save(db,row)
                    book.load(book.cursor + 1,row)
                }
                deductions(db,book)
                return
            }
            // Backups through v3 and pre-sync databases have only a daily total.
            val book = Book(meta(db,"device_id"))
            db.rawQuery("""SELECT h.sync_id,l.date,l.count_value,l.focused_seconds,l.updated_at,
                l.status,l.source,l.sync_id,l.deleted_at FROM habit_logs l JOIN habits h ON l.habit_id=h.id""",null).use { c ->
                while (c.moveToNext()) save(db,book.write("events","base:" + c.getString(7),
                    obj("habitSyncId" to c.getString(0),"date" to c.getString(1),"count" to c.getInt(2),
                        "seconds" to c.getInt(3),"action" to "BASE","status" to c.getString(5),
                        "source" to c.getString(6),"deletedAt" to if (c.isNull(8)) null else c.getLong(8)), c.getLong(4)))
            }
        }

        fun record(db: SQLiteDatabase, log: HabitLog, action: String, count: Int = 0, seconds: Int = 0, sessionId: Long? = null) {
            fun id(table: String, value: Long) = db.rawQuery("SELECT sync_id FROM $table WHERE id=?",arrayOf(value.toString())).use {
                check(it.moveToFirst())
                it.getString(0)
            }
            val op = sessionId?.let { "timer:" + id("sessions",it) } ?: uid()
            val row = Book(meta(db,"device_id")).write("events",op,obj(
                "habitSyncId" to id("habits",log.habitId),"date" to log.date,"action" to action,
                "count" to count,"seconds" to seconds),log.updatedAt)
            db.execSQL("INSERT OR IGNORE INTO sync_rows(identity,body) VALUES (?,?)",arrayOf(row.key,row.encode().toString()))
        }
        fun clearEvents(db: SQLiteDatabase) {
            val book = read(db)
            book.live("events").forEach { save(db, book.remove(it)) }
        }
        fun reset(db: SQLiteDatabase) {
            set(db,"sent","0")
            set(db,"received","0")
            set(db,"remoteEpoch","")
        }
        private fun read(db: SQLiteDatabase): Book {
            val book = Book(meta(db,"device_id"))
            db.rawQuery("SELECT seq,body FROM sync_rows ORDER BY seq",null).use {
                while (it.moveToNext()) book.load(it.getLong(0),Row.read(JSONObject(it.getString(1))))
            }
            return book
        }
        private fun deductions(db: SQLiteDatabase, book: Book) {
            db.delete("sync_deductions",null,null)
            book.deductions().forEach { (id,seconds) ->
                db.execSQL("INSERT INTO sync_deductions VALUES (?,?)",arrayOf(id,seconds))
            }
        }
    }

    private fun capture(): Book {
        val book = read(db)
        val start = book.cursor
        val source = dao.snapshot()
        for (kind in source.fields()) {
            for (o in source.getJSONArray(kind).objects()) {
                val id = if (kind == "settings") o.getString("key") else o.getString("syncId")
                if (kind == "settings" && id !in settingDefaults) continue
                book.write(kind,id,o,o.getLong("updatedAt"))
            }
        }
        book.delta(start).forEach { save(db,it) }
        return book
    }

    fun prepare(full: Boolean): JSONObject = db.transaction {
        val book = capture()
        val since = if (full) 0L else meta(this,"sent").toLong()
        book.batch(since).put("after", if (full) 0L else meta(this,"received").toLong())
            .put("epoch",meta(this,"epoch")).put("remoteEpoch",meta(this,"remoteEpoch"))
            .put("full",full || since == 0L)
    }

    data class Result(val applied: Int, val conflicts: List<Overlap>)
    fun apply(request: JSONObject, response: JSONObject): Result = db.transaction {
        check(meta(this,"epoch") == request.getString("epoch")) { "数据已恢复，请重新同步" }
        // Capture edits made while waiting for the network before merging the response.
        val book = capture()
        val start = book.cursor
        val applied = book.receive(response)
        val sentChanges = book.delta(meta(this,"sent").toLong()).filter {
            book.sequence(it) <= request.getLong("cursor") && (it.kind == "events" || it.kind == "habits")
        }
        project(book,start,sentChanges)
        set(this,"sent",request.getLong("cursor").toString())
        set(this,"received",response.getLong("cursor").toString())
        set(this,"remoteEpoch",response.getString("epoch"))
        Result(applied,book.pending())
    }

    private fun project(book: Book, start: Long, sentChanges: List<Row> = emptyList()) {
        val changes = book.delta(start)
        if (changes.isEmpty() && sentChanges.isEmpty()) return
        dao.project(book,changes + sentChanges)
        changes.forEach { save(db,it) }
        deductions(db,book)
    }
    fun resolve(overlap: Overlap, choice: String): List<Overlap> = db.transaction {
        val book = capture()
        val start = book.cursor
        book.pending().find { it.id == overlap.id }?.let { book.resolve(it,choice) }
        project(book,start)
        book.pending()
    }
    fun conflicts() = read(db).pending()
    fun summary(): String = db.transaction { capture().summary() }
}
