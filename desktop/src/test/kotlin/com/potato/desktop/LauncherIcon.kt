package com.potato.desktop

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

fun main() {
    val png = ByteArrayOutputStream()
    ImageIO.write(iconImage(), "png", png)
    val file = ByteBuffer.allocate(22 + png.size()).order(ByteOrder.LITTLE_ENDIAN)
    file.putShort(0).putShort(1).putShort(1)
    file.put(128.toByte()).put(128.toByte()).putShort(0)
    file.putShort(1).putShort(32).putInt(png.size()).putInt(22).put(png.toByteArray())
    File("build/potato.ico").writeBytes(file.array())
}
