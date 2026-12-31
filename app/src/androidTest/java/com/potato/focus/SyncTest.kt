package com.potato.focus

import androidx.test.platform.app.InstrumentationRegistry
import com.potato.focus.data.*
import com.potato.sync.*
import org.junit.*
import java.time.LocalDate

class SyncTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = PotatoDatabase(context,null)
    private val journal = Journal(db)
    @After fun close() { db.close() }

    @Test fun editAndUndoAcrossDevices() {
        val tasks = TaskDao(db)
        val id = tasks.add("初稿",1,"学习")
        val before = tasks.allTasks().single()
        val pc = Book("computer")
        val sent = journal.prepare(true)
        pc.receive(sent)
        pc.write("tasks",before.syncId,obj("tag" to "工作"))
        journal.apply(sent,pc.batch(0).put("epoch","pc"))
        check(tasks.edit(before,"定稿","学习",3))
        check(!tasks.edit(before,"冲突","学习",1))
        check(tasks.toggleCompleted(before))
        val task = tasks.allTasks().single()
        check(task.title == "定稿" && task.estimatePomodoros == 3 && task.tag == "工作")
        check(tasks.toggleCompleted(task))
        check(!tasks.toggleCompleted(task))
        check(tasks.activeTasks().single().id == id)
        tasks.delete(id)
        check(!tasks.edit(task,"已删除","工作",3))
        check(!tasks.toggleCompleted(before))
    }

    @Test fun restoreRetainsHistoryAndRejectsStaleArchive() {
        val sql = db.writableDatabase
        sql.execSQL("INSERT INTO habits(name,type,target_count,created_at,sync_id,updated_at) VALUES ('水','COUNT',4,1,'h',1)")
        val habits = HabitDao(db)
        val logs = HabitLogDao(db)
        val today = LocalDate.now()
        logs.adjustCount(1,today,2,4)
        habits.archive(1,100)
        val archived = habits.allHabits().single()
        check(habits.activeHabits().isEmpty())
        habits.archive(1,200)
        check(!habits.restoreArchived(archived))
        check(habits.restoreArchived(habits.allHabits().single()))
        check(habits.activeHabits().single().syncId == "h")
        check(logs.get(1,today)?.countValue == 2)
        val desktop = Book("desktop")
        desktop.receive(journal.prepare(true))
        check(desktop.live("habits").single().data.isNull("archivedAt"))
    }

    @Test fun roundTrip() {
        val other = Book("pc")
        val tasks = TaskDao(db)
        val task = tasks.add("读书",1,"学习")
        val first = journal.prepare(true)
        other.receive(first)
        other.write("tasks",tasks.activeTasks().single().syncId,obj("tag" to "学习计划"))
        tasks.setCompleted(task,true)
        journal.apply(first,other.batch(0).put("epoch","desktop"))
        check(tasks.allTasks().single().tag == "学习计划")
        check(tasks.activeTasks().isEmpty())
        val next = journal.prepare(false)
        other.receive(next)
        check(!other.live("tasks").single().data.isNull("completedAt"))
        check(other.receive(next) == 0)
    }

    @Test fun legacyProgressClearAndNewEntry() {
        val sql = db.writableDatabase
        sql.execSQL("INSERT INTO habits(name,type,target_count,created_at,sync_id,updated_at) VALUES ('喝水','COUNT',4,1,'h',1)")
        sql.execSQL("INSERT INTO habit_logs(habit_id,date,status,count_value,sync_id,updated_at) VALUES (1,'2026-12-11','PENDING',2,'base',1)")
        Journal.restore(sql,null)
        val pc = Book("desktop")
        val date = LocalDate.parse("2026-12-11")
        val logs = HabitLogDao(db)
        fun exchange() {
            val request = journal.prepare(true)
            pc.receive(request)
            journal.apply(request,pc.batch(0).put("epoch","desktop"))
        }
        exchange()
        check(pc.progress(pc.live("habits").single(),date.toString()).count == 2)
        val snapshot = Journal.backup(sql)
        Journal.restore(sql,snapshot)
        exchange()
        check(logs.get(1,date)!!.countValue == 2)
        logs.clearAll()
        logs.adjustCount(1,date,1,4)
        exchange()
        exchange()
        check(pc.progress(pc.live("habits").single(),date.toString()).count == 1)
        check(logs.get(1,date)!!.countValue == 1)
    }

    @Test fun concurrentCompletionAndSkip() {
        val pc = Book("desktop")
        pc.write("habits","h",obj("name" to "阅读","type" to "TIMED","targetSeconds" to 600,"createdAt" to 1L))
        journal.apply(journal.prepare(true),pc.batch(0).put("epoch","desktop"))
        val date = LocalDate.now()
        val logs = HabitLogDao(db)
        logs.markSkipped(1,date)
        pc.write("events","done",obj("habitSyncId" to "h","action" to "DONE","count" to 0,
            "seconds" to 0,"date" to date.toString()))
        val sent = journal.prepare(false)
        pc.receive(sent)
        journal.apply(sent,pc.batch(0).put("epoch","desktop"))
        check(logs.get(1,date)!!.status == HabitLogStatus.COMPLETED)
    }

    @Test fun livePeer() {
        val code = InstrumentationRegistry.getArguments().getString("pairCode")
        Assume.assumeTrue("Start emulatorPeer and supply pairCode",!code.isNullOrBlank())
        val pc = LanClient("10.0.2.2")
        val pin = pc.probe()
        val token = pc.post(pin,"pair",packet("name" to "emulator","code" to code)).getString("token")
        fun sync(full: Boolean = false) {
            val request = journal.prepare(full)
            val response = pc.post(pin,"sync",request,token)
            journal.apply(request,response)
        }
        sync(true)
        check(TaskDao(db).activeTasks().single().title == "桌面测试")
        val h = HabitDao(db).activeHabits().single()
        val logs = HabitLogDao(db)
        val today = LocalDate.now()
        logs.adjustCount(h.id,today,2,4)
        sync()
        Thread.sleep(500)
        logs.adjustCount(h.id,today,1,4)
        sync()
        sync()
        sync(true)
        val result = logs.get(h.id,today)!!
        check(result.countValue == 4 && result.status == HabitLogStatus.COMPLETED) { "Count ${result.countValue}" }
        pc.post(pin,"revoke",packet(),token)
    }
}
