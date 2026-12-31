package com.potato.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalComposeUiApi::class)
class DesktopVersionTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun desktopRuntimeResourceMatchesVersionSource() {
        val source = File("version.txt").readText().trim()
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(source))
        assertEquals(source,DesktopRelease.version)
    }

    @Test fun desktopSettingsOpensAboutVersionCard() {
        Store(temp.root).use { store ->
            LanServer(store).use { lan ->
                val timer = Timer(store)
                var clicked = -1
                val scene = ImageComposeScene(1100,710) {
                    var tab by remember { mutableIntStateOf(0) }
                    DesktopPage(store,store.state.value,timer,timer.state.value,lan,lan.state.value,
                        System.currentTimeMillis(),tab,false,"",{ clicked = it; tab = it },{},{})
                }
                try {
                    scene.render().close()
                    val at = Offset(76f,308f)
                    scene.sendPointerEvent(PointerEventType.Move,at)
                    scene.sendPointerEvent(PointerEventType.Press,at,button = PointerButton.Primary)
                    scene.sendPointerEvent(PointerEventType.Release,at,button = PointerButton.Primary)
                    assertEquals(3,clicked)
                    repeat(3) { scene.render().close() }
                    val bytes = scene.render().use { it.encodeToData()!!.bytes }
                    File("build/settings-version-${DesktopRelease.version}.png").writeBytes(bytes)
                } finally { scene.close() }
            }
        }
    }
}
