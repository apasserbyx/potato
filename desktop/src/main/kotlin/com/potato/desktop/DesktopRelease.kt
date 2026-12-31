package com.potato.desktop

/** Read the exact version packaged by Gradle, including when run from the IDE. */
internal object DesktopRelease {
    val version: String by lazy {
        checkNotNull(javaClass.getResourceAsStream("/potato-desktop-version.txt")) {
            "Desktop release metadata was not packaged"
        }.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }.also {
            check(Regex("""\d+\.\d+\.\d+""").matches(it)) { "Invalid desktop version metadata" }
        }
    }
}
