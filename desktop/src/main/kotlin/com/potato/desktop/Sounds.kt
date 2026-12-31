package com.potato.desktop

import com.sun.jna.Native
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class Tone(val label: String, val file: String?) {
    CHIME("风铃","habit_chime.wav"), BELL("清铃","habit_bell.wav"),
    WOOD("木音","habit_wood.wav"), OFF("静音",null);

    fun bytes() = checkNotNull(javaClass.getResourceAsStream("/" + requireNotNull(file))).use { it.readBytes() }
}

internal enum class Alert(val label: String, val default: Tone) {
    FOCUS("专注结束", Tone.CHIME), BREAK("休息结束", Tone.BELL), HABIT("习惯提醒", Tone.WOOD);

    val key get() = "tone_$name"
    fun selected(store: Store): Tone {
        val saved = store.value(key)
        return Tone.entries.firstOrNull { it.name == saved } ?: default
    }
    fun resolve(store: Store, presetSound: Boolean = true): Tone =
        if (this != HABIT && !presetSound && store.value("followPresetSound") != "no") Tone.OFF
        else selected(store)
}

internal interface WinSound : StdCallLibrary {
    fun PlaySoundW(data: ByteArray, module: com.sun.jna.Pointer?, flags: Int): Int
}

internal object Speaker {
    private val mutex = Mutex()
    private val windows by lazy { Native.load("winmm", WinSound::class.java) }
    // PlaySound is synchronous so the WAV buffer stays valid until playback ends.
    // Serialize simultaneous timer and habit alarms without blocking the UI.
    suspend fun play(tone: Tone): Boolean {
        if (tone == Tone.OFF) return true
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val played = runCatching {
                    windows.PlaySoundW(tone.bytes(), null, 0x0004 or 0x0002) != 0 // MEMORY | NODEFAULT
                }.getOrDefault(false)
                if (!played) runCatching { java.awt.Toolkit.getDefaultToolkit().beep() }
                played
            }
        }
    }
}
