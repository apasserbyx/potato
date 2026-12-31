package com.potato.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.ExperimentalComposeUiApi
import com.potato.sync.obj
import org.junit.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalComposeUiApi::class)
class DesktopRenderTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun renderEachPage() {
        Store(temp.root).use { store ->
            LanServer(store).use { lan ->
                val timer = Timer(store)
                store.edit {
                    val read = addTask("阅读《设计心理学》","阅读",2)
                    store.set("task",read.id)
                    addTask("修改摄影稿","创作")
                    setTaskDone(addTask("整理读书笔记","学习"),true)
                    val h = addHabit("喝水",true,8,"杯")
                    write("habits",h.id,obj().also { Reminder.MORNING.applyTo(it,null) })
                    log(h.id,"COUNT",3)
                    val walk = addHabit("散步",false,20)
                    write("habits",walk.id,obj().also { Reminder.AFTERNOON.applyTo(it,null) })
                    log(walk.id,"TIME",seconds = 1200)
                    val bedtime = addHabit("睡前阅读",false,25)
                    write("habits",bedtime.id,obj().also { Reminder.EVENING.applyTo(it,null) })
                    listOf(2,3,2,1,4,2,3).forEachIndexed { i,n ->
                        val day = LocalDate.now().minusDays(i.toLong())
                        if (i > 0) log(h.id,"COUNT",8,date = day)
                        val start = day.atTime(8,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        repeat(n) { turn ->
                            val at = start + turn * 1800000
                            write("sessions","example-$i-$turn",obj("mode" to "FOCUS","status" to "COMPLETED",
                                "startedAt" to at,"endedAt" to at + 1500000,"focusedSeconds" to 1500,
                                "taskTitle" to read.title(),"tag" to "阅读"))
                        }
                    }
                }
                for (tab in 0..4) {
                    val scene = ImageComposeScene(1180,780) {
                        DesktopPage(store,store.state.value,timer,timer.state.value,lan,lan.state.value,
                            System.currentTimeMillis(),tab,tab == 1,"",{},{},{})
                    }
                    try {
                        repeat(3) { scene.render().close() }
                        val bytes = scene.render().use { it.encodeToData()!!.bytes }
                        check(bytes.size > 10000)
                        File("build/preview-$tab.png").writeBytes(bytes)
                    } finally { scene.close() }
                }
            }
        }
    }
}
