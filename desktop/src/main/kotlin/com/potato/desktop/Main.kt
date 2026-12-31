package com.potato.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import com.potato.sync.*
import kotlinx.coroutines.*
import java.awt.Dimension
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val light = lightColorScheme(
    background = Color(0xFFF6F0E4),surface = Color(0xFFFFFBF3),surfaceVariant = Color(0xFFF1E8D9),
    onBackground = Color(0xFF241F19),onSurface = Color(0xFF241F19),onSurfaceVariant = Color(0xFF776B5C),
    primary = Color(0xFF96592F),onPrimary = Color(0xFFFFFBF3),primaryContainer = Color(0xFFEFDCC4),
    secondary = Color(0xFF506640),secondaryContainer = Color(0xFFE1E8D8),
    outline = Color(0xFFB7A991),outlineVariant = Color(0xFFE6D9C5))
private val dark = darkColorScheme(
    background = Color(0xFF151310),surface = Color(0xFF211D18),surfaceVariant = Color(0xFF312B24),
    onBackground = Color(0xFFF3EBDD),onSurface = Color(0xFFF3EBDD),onSurfaceVariant = Color(0xFFB5A792),
    primary = Color(0xFFD69A63),onPrimary = Color(0xFF321D10),primaryContainer = Color(0xFF463121),
    secondary = Color(0xFFAAC397),secondaryContainer = Color(0xFF283623),
    outline = Color(0xFF746250),outlineVariant = Color(0xFF40372C))
val colors @Composable get() = MaterialTheme.colorScheme

internal fun iconImage(): BufferedImage {
    val image = BufferedImage(128,128,BufferedImage.TYPE_INT_ARGB)
    with(image.createGraphics()) {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
        color = java.awt.Color(0xB5743F)
        fillOval(10,26,109,99)
        color = java.awt.Color(0xD59963)
        fillOval(22,34,58,49)
        color = java.awt.Color(0x78452C)
        fillOval(39,64,14,15); fillOval(78,51,11,12); fillOval(60,89,10,11)
        color = java.awt.Color(0x6F865E)
        rotate(-0.48,86.0,20.0); fillOval(65,9,43,22)
        dispose()
    }
    return image
}
private fun icon() = BitmapPainter(iconImage().toComposeImageBitmap())

fun main(args: Array<String>) {
    val image = System.getProperty("jpackage.app-path")?.let { File(it).absoluteFile.parentFile }
    val dir = profileDirectory(args, File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")), image)
    check(dir.isDirectory || dir.mkdirs()) { "无法创建 Potato 数据目录。" }
    val lock = RandomAccessFile(File(dir,"desktop.lock"),"rw").channel.tryLock()
    if (lock == null) {
        File(dir,"show").writeText("show")
        return
    }
    val store = Store(dir)
    val timer = Timer(store)
    val lan = LanServer(store)
    val logo = icon()
    application {
        val book by store.state.collectAsState()
        val network by lan.state.collectAsState()
        val clock by timer.state.collectAsState()
        var night by remember { mutableStateOf(store.value("theme") == "dark") }
        var visible by remember { mutableStateOf(true) }
        var showCount by remember { mutableIntStateOf(0) }
        var notice by remember { mutableStateOf("") }
        var tab by remember { mutableIntStateOf(0) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        val tray = rememberTrayState()
        val windowState = rememberWindowState(width = 1120.dp,height = 760.dp,position = WindowPosition(Alignment.Center))
        fun show() { visible = true; windowState.isMinimized = false; showCount++ }
        fun notify(text: String) {
            notice = text
            if (isTraySupported) runCatching { tray.sendNotification(Notification("Potato",text)) }
        }
        if (isTraySupported) Tray(icon = logo,state = tray,tooltip = if (clock.active)
            "Potato · " + duration(clock.display(now)) else "Potato",onAction = ::show,menu = {
            Item("打开 Potato",onClick = ::show)
            if (clock.active) Item(if (clock.paused) "继续" else "暂停",onClick = { timer.toggle() })
            Separator()
            Item("退出",onClick = ::exitApplication)
        })
        LaunchedEffect(Unit) {
            val saved = store.value("listen")
            if (saved.isNotEmpty()) withContext(Dispatchers.IO) {
                runCatching { if (syncNetworks().any { it.ip == saved }) lan.start(saved) else error("网络已变更，请到「设备同步」重新选择同步地址") }
                    .onFailure { notice = it.message.orEmpty() }
            }
        }
        LaunchedEffect(Unit) {
            var lastMinute = -1L
            val marker = File(dir,"show")
            while (true) {
                now = System.currentTimeMillis()
                if (marker.exists()) { marker.delete(); show() }
                val current = timer.state.value
                if (current.plan > 0 && !current.paused && current.display(now) == 0L) {
                    timer.finish(now,due = true)
                    notify(if (current.rest) "休息结束，可以开始下一轮了" else "专注完成 · 已保存本次记录")
                    val alert = if (current.rest) Alert.BREAK else Alert.FOCUS
                    val presetSound = book.get("presets",current.json.str("preset"))?.data?.optBoolean("sound",true) != false
                    val tone = alert.resolve(store,presetSound)
                    launch { Speaker.play(tone) }
                }
                if (lastMinute != now / 60000) {
                    lastMinute = now / 60000
                    val names = reminders(store,book,LocalDateTime.now())
                    if (names.isNotEmpty()) {
                        notify("习惯提醒 · " + names.joinToString("、"))
                        val tone = Alert.HABIT.resolve(store)
                        launch { Speaker.play(tone) }
                    }
                }
                delay(500)
            }
        }

        Window(onCloseRequest = { if (isTraySupported) visible = false else exitApplication() },
            state = windowState,visible = visible,title = "Potato · 专注与习惯",icon = logo,
            onPreviewKeyEvent = { event ->
                if (event.isCtrlPressed && event.type == KeyEventType.KeyDown && event.key == Key.Spacebar && clock.active) {
                    timer.toggle(); true
                } else false
            }) {
            LaunchedEffect(visible,showCount) {
                window.minimumSize = Dimension(880,620)
                if (visible) { window.toFront(); window.requestFocus() }
            }
            DesktopPage(store,book,timer,clock,lan,network,now,tab,night,notice,
                { tab = it },{ night = !night; store.set("theme",if (night) "dark" else "light") },{ notice = "" })
        }
        DisposableEffect(Unit) { onDispose { lan.close(); store.close(); lock.release() } }
    }
}

@Composable private fun Nav(text: String, icon: ImageVector, selected: Boolean, go: () -> Unit) {
    val ink = if (selected) colors.primary else colors.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(if (selected) colors.primaryContainer else Color.Transparent).clickable(onClick = go)
        .padding(14.dp,13.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,tint = ink,modifier = Modifier.size(21.dp))
        Text(text,color = ink,fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable internal fun DesktopPage(store: Store,book: Book,timer: Timer,clock: Clock,lan: LanServer,
    network: LanState,now: Long,tab: Int,night: Boolean,notice: String,selectTab: (Int) -> Unit,
    toggleTheme: () -> Unit,dismiss: () -> Unit) {
    val logo = remember { icon() }
    MaterialTheme(colorScheme = if (night) dark else light) {
        Surface(Modifier.fillMaxSize(),color = colors.background) {
            Row {
                Column(Modifier.width(175.dp).fillMaxHeight().background(colors.surface).padding(16.dp,25.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(logo,null,Modifier.size(38.dp))
                        Text(" Potato",fontWeight = FontWeight.Bold,fontSize = 23.sp)
                    }
                    Spacer(Modifier.height(23.dp))
                    val icons = listOf(Icons.Rounded.Timer,Icons.Rounded.CheckCircleOutline,
                        Icons.Rounded.BarChart,Icons.Rounded.Tune)
                    listOf("专注","习惯","数据","设置").forEachIndexed { i,name ->
                        Nav(name,icons[i],tab == i) { selectTab(i) }
                    }
                    Spacer(Modifier.weight(1f))
                    if (clock.active && tab != 0) TextButton({ selectTab(0) }) {
                        Text((if (clock.paused) "已暂停  " else "计时中  ") + duration(clock.display(now)))
                    }
                    Nav("设备同步",Icons.Rounded.Sync,tab == 4) { selectTab(4) }
                    val pending = remember(book) { book.pending().size }
                    Text(when {
                        pending > 0 -> "$pending 组重叠待处理"
                        network.ip.isEmpty() -> "仅在本机运行"
                        network.peer.isEmpty() -> "等待配对"
                        else -> "已配对 · " + network.peer
                    },color = if (pending > 0) colors.error else colors.onSurfaceVariant,
                        fontSize = 12.sp,modifier = Modifier.padding(start = 13.dp))
                }
                Column(Modifier.weight(1f).padding(28.dp,22.dp),verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(listOf("今日专注","我的习惯","数据回顾","设置","设备同步")[tab],
                            fontWeight = FontWeight.Bold,fontSize = 26.sp,modifier = Modifier.weight(1f))
                        Text(LocalDateTime.now().format(DateTimeFormatter.ofPattern("M 月 d 日  EEEE",java.util.Locale.CHINA)),
                            fontSize = 14.sp,color = colors.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        IconButton({ toggleTheme() }) {
                            Icon(if (night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,"切换主题")
                        }
                    }
                    if (notice.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(notice,Modifier.weight(1f),color = colors.secondary)
                        TextButton({ dismiss() }) { Text("知道了") }
                    }
                    when (tab) {
                        0 -> FocusPage(store,book,timer,clock,now) { selectTab(1) }
                        1 -> HabitsPage(store,book,timer) { selectTab(0) }
                        2 -> StatsPage(store,book)
                        3 -> Preferences(store,book)
                        else -> Connections(store,book,lan,network,now)
                    }
                }
            }
        }
    }
}
