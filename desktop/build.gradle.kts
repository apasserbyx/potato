plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    application
}

application { mainClass.set("com.potato.desktop.MainKt") }
tasks.processResources {
    from(layout.projectDirectory.file("version.txt")) {
        rename { "potato-desktop-version.txt" }
    }
}
dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:1.7.3")
    implementation("org.jetbrains.compose.material3:material3-desktop:1.7.3")
    implementation("org.jetbrains.compose.material:material-icons-extended-desktop:1.7.3")
    implementation("org.json:json:20240303")
    implementation("org.xerial:sqlite-jdbc:3.47.1.0")
    implementation("org.slf4j:slf4j-nop:2.0.16")
    implementation("org.jmdns:jmdns:3.5.10")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.79")
    implementation("net.java.dev.jna:jna-platform:5.6.0")
    testImplementation("junit:junit:4.13.2")
}

sourceSets.main { resources.srcDir("../app/src/main/res/raw") }

tasks.register<JavaExec>("emulatorPeer") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.potato.desktop.ExchangeTestKt")
}

tasks.register<JavaExec>("launcherIcon") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.potato.desktop.LauncherIconKt")
}

tasks.register<Sync>("runtimeJars") {
    into(layout.buildDirectory.dir("runtime"))
    from(configurations.runtimeClasspath, tasks.jar)
}
