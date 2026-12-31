package com.potato.focus

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.potato.focus.data.*
import org.junit.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Opt-in only. Seed an empty, disposable emulator and capture the real release UI for the static site. */
class ShowcaseTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun captureDemo() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("showcase") == "PotatoTest")
        check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val app = ui.activity.application as PotatoApp
        val demo = File(app.cacheDir,"demo-data")
        val today = LocalDate.now()
        if (!demo.exists()) {
            check(app.tasks.allTasksIncludingDeleted().isEmpty() && app.habits.allHabitsIncludingDeleted().isEmpty())
            check(app.sessions.allSessionsIncludingDeleted().isEmpty() && !app.sync.state.value.paired)
            val done = app.tasks.add("整理读书笔记",1,"学习")
            app.tasks.setCompleted(done,true)
            app.tasks.add("修改摄影稿",1,"创作")
            app.tasks.add("阅读《设计心理学》",2,"阅读")
            val read = app.tasks.activeTasks().first { it.tag == "阅读" }
            app.settings.selectTask(read)
            val now = System.currentTimeMillis()
            val habits = listOf(
                Habit(0,"喝水","water","#557798",HabitType.COUNT,0,8,"杯",127,HabitReminderSlot.MORNING,
                    true,iconType = HabitIconType.BUILTIN,note = "",sortOrder = 0,archivedAt = null,createdAt = now - 864000000),
                Habit(0,"散步","run","#648351",HabitType.TIMED,1200,0,"",127,HabitReminderSlot.AFTERNOON,
                    true,iconType = HabitIconType.BUILTIN,note = "",sortOrder = 1,archivedAt = null,createdAt = now - 864000000),
                Habit(0,"睡前阅读","book","#96592F",HabitType.TIMED,1500,0,"",127,HabitReminderSlot.EVENING,
                    true,iconType = HabitIconType.BUILTIN,note = "",sortOrder = 2,archivedAt = null,createdAt = now - 864000000))
            val ids = habits.map(app.habits::insert)
            for (d in 1..5) ids.forEach { app.habitLogs.markCompleted(it,today.minusDays(d.toLong())) }
            app.habitLogs.adjustCount(ids[0],today,3,8)
            app.habitLogs.markCompleted(ids[1],today)
            listOf(2,3,2,1,4,2,3).forEachIndexed { index, count ->
                val start = today.minusDays(index.toLong()).atTime(8,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                repeat(count) { n ->
                    val at = start + n * 1800000L
                    val session = app.sessions.insertRunning(SessionMode.FOCUS,1500,null,read,at)
                    app.sessions.finish(session,SessionStatus.COMPLETED,at + 1500000,1500,0)
                }
            }
            demo.writeText("PotatoTest")
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun capture(name: String) {
            ui.waitForIdle()
            instrumentation.waitForIdleSync()
            Thread.sleep(600)
            val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            File(app.cacheDir,"demo-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            bitmap.recycle()
        }
        val read = app.tasks.activeTasks().first { it.tag == "阅读" }
        app.settings.selectTask(read)
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("阅读《设计心理学》").assertIsDisplayed()
        capture("focus")
        ui.onNodeWithContentDescription("选择任务").performClick()
        ui.onNodeWithText("任务进度  1 / 3").assertIsDisplayed()
        capture("tasks")
        ui.onAllNodesWithContentDescription("完成任务")[0].performClick()
        ui.onNodeWithText("任务进度  2 / 3").assertExists()
        ui.onNodeWithText("已完成 2").performClick()
        ui.onNodeWithText("阅读《设计心理学》").assertIsDisplayed()
        ui.onAllNodesWithContentDescription("撤回完成")[0].performClick()
        ui.onNodeWithText("任务进度  1 / 3").assertExists()
        ui.onNodeWithText("待办 2").performClick()
        ui.onAllNodesWithContentDescription("任务选项")[0].performClick()
        ui.onNodeWithText("编辑任务").performClick()
        ui.onNodeWithText("保存任务").performClick()
        ui.onNodeWithText("阅读《设计心理学》").performClick()
        ui.onNodeWithText("习惯").performClick()
        ui.onNodeWithText("喝水").assertIsDisplayed()
        capture("habits")
        ui.onNodeWithText("数据").performClick()
        ui.onNodeWithText("最近 7 天").assertExists()
        capture("stats")
        ui.onNodeWithText("设置").performClick()
        ui.onNodeWithText("配对").performScrollTo().performClick()
        ui.onNodeWithText("查看电脑指纹").performScrollTo().assertIsDisplayed()
    }
}
