package com.potato.desktop

import java.io.File

/** Default profile is deliberately unchanged so upgrades discover existing records. */
internal fun profileDirectory(args: Array<String>, local: File, image: File?): File {
    val portable = args.contains("--portable")
    return if (portable) {
        requireNotNull(image) { "便携模式需要使用 Windows 包内的 Potato.exe。" }
        File(image, "PotatoData")
    } else File(local, "Potato")
}
