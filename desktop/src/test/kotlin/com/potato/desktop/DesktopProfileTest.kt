package com.potato.desktop

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DesktopProfileTest {
    @Test fun upgradeKeepsDefaultAndPortableIsSeparate() {
        val local = File("normal-local")
        val image = File("portable-image")
        assertEquals(File(local, "Potato"), profileDirectory(emptyArray(),local,image))
        assertEquals(File(image,"PotatoData"), profileDirectory(arrayOf("--portable"),local,image))
        assertNotEquals(profileDirectory(emptyArray(),local,image),profileDirectory(arrayOf("--portable"),local,image))
    }
    @Test(expected=IllegalArgumentException::class)
    fun portableNeverFallsBackToRealProfile() { profileDirectory(arrayOf("--portable"),File("local"),null) }
}
