package com.potato.desktop

import com.potato.sync.*
import org.junit.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class ExchangeTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun sharedReminderSlotsRespectLocalOptInAndCompletion() {
        Store(temp.root).use { store ->
            val today = LocalDate.of(2026,12,31)
            val now = today.atTime(8,30)
            val book = Book("pc")
            val habit = book.addHabit("伸展",true,1)
            val fields = obj()
            Reminder.MORNING.applyTo(fields,null)
            book.write("habits",habit.id,fields)
            check(reminders(store,book,now).isEmpty())
            store.set("remind","yes")
            check(reminders(store,book,now) == listOf("伸展"))
            book.setPref("habit_morning_enabled","false")
            check(reminders(store,book,now).isEmpty())
            Reminder.INDEPENDENT.applyTo(fields,511)
            book.write("habits",habit.id,fields)
            check(reminders(store,book,now).isEmpty())
            check(reminders(store,book,now.plusMinutes(1)) == listOf("伸展"))
            book.log(habit.id,"COUNT",1,date = today)
            check(reminders(store,book,now.plusMinutes(1)).isEmpty())
            check(reminders(store,book,now.plusDays(1).plusMinutes(1)) == listOf("伸展"))
            Reminder.NONE.applyTo(fields,null)
            book.write("habits",habit.id,fields)
            check(reminders(store,book,now.plusDays(1).plusMinutes(1)).isEmpty())
        }
    }
    @Test fun networkLabelsAndAddressValidation() {
        check(networkKind("Remote NDIS based Internet Sharing Device") == NetworkKind.USB)
        check(networkKind("Wi-Fi Direct Virtual Adapter") == NetworkKind.VIRTUAL)
        check(networkKind("sing-tun Tunnel") == NetworkKind.VIRTUAL)
        check(networkKind("Intel Wireless-AC") == NetworkKind.WIFI)
        check(networkKind("Ethernet") == NetworkKind.LAN)
        check(localHost("  https://192.168.5.7:38761/  ") == "192.168.5.7")
        check(localHost("10.001.1.3") == "10.1.1.3")
        listOf("8.8.8.8","https://site.invalid","192.168.1.256","192.168.1.2:80","10.1.1.1/a","10.1.1.1@10.1.1.2")
            .forEach { check(runCatching { localHost(it) }.isFailure) }
    }

    @Test fun concurrentUndoDoesNotConsumeNextCheckIn() {
        val base = Book("phone")
        val habit = base.addHabit("水",true,4)
        fun event(b: Book, id: String, time: Long, n: Int) =
            b.write("events",id,obj("habitSyncId" to habit.id,"date" to "2026-12-31","count" to n,
                "action" to "COUNT","seconds" to 0),time)
        event(base,"original",100,1)
        val pc = Book("desktop").apply { receive(base.batch(0)) }
        event(base,"phone",200,-1)
        event(pc,"desktop",201,-1)
        base.receive(pc.batch(0))
        check(base.progress(habit,"2026-12-31").count == 0)
        event(base,"new",300,1)
        pc.receive(base.batch(0))
        check(pc.receive(base.batch(0)) == 0)
        check(listOf(base,pc).all { it.progress(habit,"2026-12-31").count == 1 })
    }

    @Test fun staleDeletionCannotOverrideResolvedOverlap() {
        fun snapshot(device: String, id: String) = Book(device).apply {
            write("sessions",id,obj("mode" to "OPEN","status" to "COMPLETED","startedAt" to 0L,
                "endedAt" to 120000L,"focusedSeconds" to 120))
        }
        val pc = snapshot("a","first")
        pc.receive(snapshot("b","second").batch(0))
        val overlap = pc.pending().single()
        pc.resolve(overlap,"keep")
        pc.resolve(overlap,"first")
        check(pc.focus().size == 2)
    }
    @Test fun reminderSounds() {
        Store(temp.root).use { store ->
            check(Alert.FOCUS.resolve(store) == Tone.CHIME)
            check(Alert.BREAK.resolve(store,false) == Tone.OFF)
            check(Alert.HABIT.resolve(store,false) == Tone.WOOD)
            store.set("followPresetSound","no")
            store.set(Alert.FOCUS.key,Tone.BELL.name)
            store.set(Alert.HABIT.key,Tone.OFF.name)
        }
        Store(temp.root).use { store ->
            check(Alert.FOCUS.resolve(store,false) == Tone.BELL)
            check(Alert.HABIT.resolve(store) == Tone.OFF)
            check(store.state.value.cursor == 0L)
        }
        for (tone in Tone.entries.filter { it != Tone.OFF }) {
            val wav = tone.bytes()
            check(wav.decodeToString(0,4) == "RIFF" && wav.decodeToString(8,12) == "WAVE")
            if (System.getenv("POTATO_TEST_AUDIO") == "1") {
                kotlinx.coroutines.runBlocking { check(Speaker.play(tone)) }
            }
        }
    }
    @Test(timeout = 45000) fun slowUsbHandshake() {
        val local = java.net.InetAddress.getByName("127.0.0.1")
        Store(temp.root).use { db ->
            LanServer(db).use { server ->
                server.start(local.hostAddress,0,false)
                java.net.ServerSocket(0,1,local).use { relay ->
                    // TCP connects immediately, but TLS must wait longer than the old 5 s limit.
                    val worker = kotlin.concurrent.thread(isDaemon = true) {
                        relay.accept().use { phone ->
                            Thread.sleep(6000)
                            java.net.Socket(local,server.port).use { desktop ->
                                kotlin.concurrent.thread(isDaemon = true) {
                                    runCatching { phone.getInputStream().copyTo(desktop.getOutputStream()) }
                                    runCatching { desktop.shutdownOutput() }
                                }
                                runCatching { desktop.getInputStream().copyTo(phone.getOutputStream()) }
                            }
                        }
                    }
                    val client = LanClient(local.hostAddress,relay.localPort)
                    check(client.probe() == server.state.value.pin)
                    worker.join(2000)
                }
            }
        }
    }
    @Test fun pairingRetryAndRevocation() {
        Store(temp.root).use { db ->
            LanServer(db).use { server ->
                server.start("127.0.0.1",0,false)
                server.openPairing()
                val pc = LanClient("127.0.0.1",server.port)
                val pin = pc.probe()
                check(pin == server.state.value.pin)
                val pair = packet("name" to "test", "code" to server.state.value.code)
                check(runCatching { pc.post(pin,"pair",packet("code" to "invalid")) }.isFailure)
                val token = pc.post(pin,"pair",pair).getString("token")
                check(runCatching { pc.post(pin,"pair",pair) }.isFailure)
                val phone = Book("phone")
                val habit = phone.addHabit("水",true,4)
                phone.log(habit.id,"COUNT",2)
                val request = phone.batch(0).put("epoch","test").put("full",true)
                val first = pc.post(pin,"sync",request,token)
                check(pc.post(pin,"sync",request,token).getInt("applied") == 0)
                db.edit { log(habit.id,"COUNT",1) }
                phone.log(habit.id,"COUNT",1)
                val delta = phone.batch(request.getLong("cursor")).put("epoch","test").put("full",false)
                    .put("after",first.getLong("cursor")).put("remoteEpoch",first.getString("epoch"))
                val response = pc.post(pin,"sync",delta,token)
                phone.receive(response)
                check(phone.receive(response) == 0)
                check(phone.progress(habit,LocalDate.now().toString()).count == 4)
                check(db.state.value.progress(habit,LocalDate.now().toString()).count == 4)
                server.revoke()
                check(runCatching { pc.post(pin,"sync",request,token) }.isFailure)
            }
        }
    }
    @Test fun pausedTimerRecoveryAndSettlement() {
        Store(temp.root).use {
            val clock = Timer(it)
            clock.start("OPEN",0,null,null,null,1000)
            clock.toggle(11000)
        }
        Store(temp.root).use {
            val clock = Timer(it)
            check(clock.state.value.paused)
            clock.toggle(21000)
            clock.finish(31000)
            clock.finish(31000)
            check(it.state.value.focus().single().data.getInt("focusedSeconds") == 20)
        }
    }
    @Test fun fieldMergeDeleteWinsAndOverlap() {
        val a = Book("a")
        val b = Book("b")
        val t = a.addTask("读书")
        b.receive(a.batch(0))
        a.write("tasks",t.id,obj("title" to "阅读"),t.time + 1)
        b.write("tasks",t.id,obj("completedAt" to 10),t.time + 2)
        a.receive(b.batch(0))
        check(a.live("tasks").single().title() == "阅读")
        check(a.live("tasks").single().data.getInt("completedAt") == 10)
        b.remove(t)
        a.write("tasks",t.id,obj("title" to "late"),t.time + 10000)
        a.receive(b.batch(0))
        b.receive(a.batch(0))
        check(a.live("tasks").isEmpty() && b.live("tasks").isEmpty())
        fun session(start: Long) = obj("mode" to "FOCUS","status" to "COMPLETED","startedAt" to start,
            "endedAt" to start + 1800000,"focusedSeconds" to 1800)
        a.write("sessions","s1",session(0))
        b.write("sessions","s2",session(600000))
        a.receive(b.batch(0))
        a.resolve(a.pending().single(),"union")
        b.receive(a.batch(0))
        check(b.pending().isEmpty() && b.deductions()["s2"] == 1200)
    }
    @Test fun multiPageAndRollback() {
        Store(temp.root).use { db ->
            val a = Book("phone")
            repeat(501) { a.addTask("read $it") }
            check(a.batch(0).getJSONArray("pages").length() == 2)
            a.logMissingParent()
            check(runCatching { db.edit { receive(a.batch(0)) } }.isFailure)
            check(db.state.value.cursor == 0L)
        }
    }
    private fun Book.logMissingParent() = write("events",uid(),obj("habitSyncId" to "missing",
        "action" to "TIME","date" to "2026-01-01","seconds" to 1,"count" to 0))
}

// Explicitly launched for the isolated Android emulator smoke test. Binds to host loopback only.
fun main() {
    val dir = kotlin.io.path.createTempDirectory("potato-test").toFile()
    Store(dir).use { db ->
        db.edit { addTask("桌面测试"); addHabit("喝水",true,4) }
        LanServer(db).use { server ->
            server.start("127.0.0.1",PORT,false)
            server.openPairing()
            val marker = File("build/test-code")
            marker.writeText(server.state.value.code)
            try {
                val end = System.nanoTime() + TimeUnit.MINUTES.toNanos(4)
                while (System.nanoTime() < end && server.state.value.peer.isEmpty()) Thread.sleep(100)
                check(server.state.value.peer.isNotEmpty())
                while (System.nanoTime() < end && server.state.value.peer.isNotEmpty()) {
                    db.edit {
                        val h = live("habits").single()
                        if (live("events").size == 1) log(h.id,"COUNT",1)
                    }
                    Thread.sleep(100)
                }
                check(db.state.value.live("events").size == 3)
                println("Android ↔ desktop exchange passed")
            } finally { marker.delete() }
        }
    }
}
