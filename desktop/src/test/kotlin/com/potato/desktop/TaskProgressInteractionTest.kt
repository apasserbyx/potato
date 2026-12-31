package com.potato.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalComposeUiApi::class)
class TaskProgressInteractionTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun clickCheckboxAndUndoThroughRenderedDesktopScreen() {
        Store(temp.root).use { store ->
            LanServer(store).use { lan ->
                val timer = Timer(store)
                store.set("reduceTaskAnimation","yes")
                store.edit {
                    addTask("写完笔记","学习")
                    addTask("整理资料","整理")
                }
                val now = System.currentTimeMillis()
                val scene = ImageComposeScene(1100,710) {
                    val book by store.state.collectAsState()
                    DesktopPage(store,book,timer,timer.state.value,lan,lan.state.value,now,0,false,"",{},{},{})
                }
                try {
                    fun click(x: Float,y: Float) {
                        val at = Offset(x,y)
                        scene.sendPointerEvent(PointerEventType.Move,at)
                        scene.sendPointerEvent(PointerEventType.Press,at,button = PointerButton.Primary)
                        scene.sendPointerEvent(PointerEventType.Release,at,button = PointerButton.Primary)
                    }
                    scene.render().close()
                    click(738f,333f)
                    assertEquals(TaskProgress(1,2),taskProgress(store.state.value.live("tasks")))
                    repeat(3) { scene.render().close() }
                    val bytes = scene.render().use { it.encodeToData()!!.bytes }
                    File("build/task-progress-completed.png").writeBytes(bytes)
                    click(1016f,248f)
                    assertEquals(TaskProgress(0,2),taskProgress(store.state.value.live("tasks")))
                    scene.render().close()
                } finally {
                    scene.close()
                }
            }
        }
    }
}
