package com.potato.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.potato.sync.*
import com.potato.sync.Row as Entry
import java.time.LocalDate

fun duration(seconds: Long) = if (seconds < 3600) "%02d:%02d".format(seconds / 60,seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
fun Book.total(date: LocalDate): Int {
    val minus = deductions()
    return focus().filter { day(it.data.getLong("startedAt")) == date }
        .sumOf { it.data.getInt("focusedSeconds") - (minus[it.id] ?: 0) }
}

@Composable fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(colors.surface).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),content = body)
}
@Composable fun Heading(text: String) = Text(text,fontSize = 18.sp,fontWeight = FontWeight.SemiBold)
@Composable fun Quiet(text: String,modifier: Modifier = Modifier) =
    Text(text,modifier,color = colors.onSurfaceVariant,fontSize = 13.sp,lineHeight = 20.sp)
@Composable fun Line(text: String,modifier: Modifier = Modifier) =
    Text(text,modifier,fontSize = 15.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
@Composable fun Segment(text: String, active: Boolean, click: () -> Unit) {
    Text(text,fontSize = 14.sp,color = if (active) colors.primary else colors.onSurfaceVariant,
        modifier = Modifier.clip(CircleShape).background(if (active) colors.primaryContainer else colors.surfaceVariant)
            .clickable(onClick = click).padding(17.dp,9.dp))
}
@Composable fun Confirm(title: String, description: String, dismiss: () -> Unit, act: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,title = { Heading(title) },text = { Text(description) },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { Button({ act(); dismiss() }) { Text("确认") } })
}

@Composable fun FocusPage(store: Store, book: Book, timer: Timer, clock: Clock, now: Long, habits: () -> Unit) {
    var taskId by remember { mutableStateOf(store.value("task")) }
    var presetId by remember { mutableStateOf(store.value("preset")) }
    val tasks = book.live("tasks").sortedByDescending { it.data.optLong("createdAt") }
    val task = tasks.find { it.id == taskId && it.data.isNull("completedAt") }
    val presets = book.live("presets").sortedBy { it.data.optInt("sortOrder") }
    val preset = presets.find { it.id == presetId } ?: book.defaultPreset()
    val base = preset?.data?.optInt("focusMin") ?: 25
    var minutes by remember(base,presetId) { mutableIntStateOf(base) }
    var stopwatch by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val today = day(now)
    val total = remember(book,today) { book.total(today) }
    val goal = book.pref("daily_goal_minutes").toInt()
    val ink = if (clock.rest) colors.secondary else colors.primary
    val track = if (clock.rest) colors.secondaryContainer else colors.primaryContainer
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1.25f).fillMaxHeight(),verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Panel(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!clock.active) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Segment("土豆钟",!stopwatch) { stopwatch = false }
                        Segment("正计时",stopwatch) { stopwatch = true }
                    } else Text(when {
                        clock.paused -> "已暂停"
                        clock.rest -> "休息一下"
                        else -> "专注中"
                    },color = ink,fontWeight = FontWeight.SemiBold)
                    val seconds = if (clock.active) clock.display(now) else if (stopwatch) 0 else minutes * 60L
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(6.dp).aspectRatio(1f)) {
                            val d = minOf(size.width,size.height,312.dp.toPx()) - 12.dp.toPx()
                            val offset = androidx.compose.ui.geometry.Offset((size.width-d)/2,(size.height-d)/2)
                            val style = Stroke(width = 8.dp.toPx(),cap = StrokeCap.Round)
                            drawCircle(track,d / 2,style = style)
                            val portion = when {
                                !clock.active -> 0.012f
                                clock.plan == 0 -> (seconds % 60) / 60f
                                else -> 1f - seconds / clock.plan.toFloat()
                            }
                            drawArc(ink,-90f,360f * portion,false,offset,androidx.compose.ui.geometry.Size(d,d),style = style)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val title = if (clock.active) clock.json.str("title") else task?.title().orEmpty()
                            Quiet(title.ifEmpty { "自由专注" }.take(13))
                            Text(duration(seconds),fontSize = if (seconds >= 3600) 40.sp else 58.sp,
                                fontWeight = FontWeight.Light,letterSpacing = (-1).sp)
                            if (!clock.active && !stopwatch) Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton({ minutes = (minutes - 5).coerceAtLeast(1) }) { Icon(Icons.Rounded.Remove,"减五分钟") }
                                Box {
                                    TextButton({ menu = true }) { Text((preset?.title() ?: "经典 25/5").take(10)) }
                                    DropdownMenu(menu,{ menu = false }) {
                                        if (presets.isEmpty()) DropdownMenuItem({ Text("经典 25/5") },{ minutes = 25; menu = false })
                                        presets.forEach { p -> DropdownMenuItem({ Text(p.title()) },{
                                            presetId = p.id; store.set("preset",p.id); minutes = p.data.getInt("focusMin"); menu = false
                                        }) }
                                    }
                                }
                                IconButton({ minutes = (minutes + 5).coerceAtMost(240) }) { Icon(Icons.Rounded.Add,"加五分钟") }
                            } else Quiet(if (clock.active) "Ctrl + 空格  暂停 / 继续" else "结束时自动保存")
                        }
                    }
                    if (!clock.active) Button({ timer.start(if (stopwatch) "OPEN" else "FOCUS",
                        if (stopwatch) 0 else minutes * 60,task,null,preset) },Modifier.width(204.dp).height(49.dp)) {
                        Icon(Icons.Rounded.PlayArrow,null)
                        Text(if (stopwatch) " 开始计时" else " 开始专注",fontSize = 16.sp)
                    } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button({ timer.toggle() }) { Text(if (clock.paused) "继续" else "暂停") }
                        OutlinedButton({ confirm = true }) { Text("结束") }
                    }
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Line("今日目标",Modifier.weight(1f))
                    Text("${total / 60} / $goal 分钟",color = colors.primary,fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { (total / 60f / goal).coerceAtMost(1f) },
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),trackColor = colors.surfaceVariant)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Tasks(store,tasks,task,clock.active) { taskId = it; store.set("task",it) }
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Heading("今日习惯")
                    Spacer(Modifier.weight(1f))
                    TextButton(habits) { Text("管理") }
                }
                val list = book.activeHabits().filter { it.scheduled(today) }
                if (list.isEmpty()) {
                    Quiet("记录喝水次数，或为阅读留一段时间。")
                    OutlinedButton(habits) { Text("添加习惯") }
                }
                list.forEach { h -> HabitLine(store,book,h,timer) {} }
            }
        }
    }
    if (confirm) Confirm("结束本次计时？","已投入的时间会保存到记录中。",{ confirm = false }) { timer.finish() }
}

@Composable private fun Tasks(store: Store, tasks: List<Entry>, task: Entry?, locked: Boolean, select: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var estimate by remember { mutableStateOf("1") }
    var done by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Entry?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val animate = rememberTaskAnimation(store)
    val progress = remember(tasks) { taskProgress(tasks) }
    var completion by remember { mutableStateOf<TaskDoneToken?>(null) }
    var revertNotice by remember { mutableStateOf("") }
    LaunchedEffect(completion) {
        if (completion != null) {
            delay(6000)
            completion = null
        }
    }
    LaunchedEffect(revertNotice) {
        if (revertNotice.isNotEmpty()) {
            delay(3000)
            revertNotice = ""
        }
    }
    fun undo(token: TaskDoneToken) {
        val restored = store.edit { undoTaskDone(token) }
        completion = null
        revertNotice = if (restored) "已撤销完成" else "任务已在别处更新，原状态保留"
    }
    fun add() {
        if (title.isBlank()) return
        val t = store.edit { addTask(title,tag.trim(),estimate.toIntOrNull()?.coerceIn(1,20) ?: 1) }
        if (!locked) select(t.id)
        title = ""; tag = ""; estimate = "1"; done = false
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading(if (done) "已完成" else "待办任务")
            Spacer(Modifier.weight(1f))
            TextButton({ done = !done }) { Text(if (done) "待办 ${progress.total - progress.done}" else "已完成 ${progress.done}") }
        }
        TaskProgressPanel(progress,animate)
        val token = completion
        if (animate) {
            AnimatedVisibility(visible = token != null || revertNotice.isNotEmpty(),
                enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                TaskFeedback(token,revertNotice,::undo)
            }
        } else TaskFeedback(token,revertNotice,::undo)
        OutlinedTextField(title,{ title = it.take(120) },Modifier.fillMaxWidth().onPreviewKeyEvent {
            if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { add(); true } else false
        },singleLine = true,placeholder = { Text("添加任务") },shape = RoundedCornerShape(16.dp),
            trailingIcon = { IconButton(::add,enabled = title.isNotBlank()) { Icon(Icons.Rounded.AddCircle,"添加") } })
        if (title.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(tag,{ tag = it.take(25) },Modifier.weight(1f),singleLine = true,label = { Text("标签") })
            OutlinedTextField(estimate,{ estimate = it.filter(Char::isDigit).take(2) },Modifier.width(95.dp),
                singleLine = true,label = { Text("土豆数") })
        }
        val list = tasks.filter { it.data.isNull("completedAt") != done }
        if (list.isEmpty()) Quiet(when {
            done -> "暂无已完成任务"
            progress.allDone -> "可以在「已完成」里撤回任务，也可以添加新任务。"
            else -> "按回车添加，点选任务开始专注。"
        })
        list.forEach { t ->
            val selected = task?.id == t.id
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(
                if (selected) colors.primaryContainer else colors.surface)
                .clickable(enabled = !locked && !done) { select(if (selected) "" else t.id) },
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(done,{
                    val change = store.edit { setTaskDone(t,it) }
                    if (change != null) {
                        revertNotice = ""
                        completion = if (it) change else null
                    }
                },modifier = Modifier.semantics { stateDescription = if (done) "已完成：${t.title()}" else "待办：${t.title()}" })
                Column(Modifier.weight(1f)) {
                    Line(t.title())
                    Quiet(t.data.str("tag").ifEmpty { "未分类" } + " · ${t.data.optInt("estimatePomodoros",1)} 个土豆")
                }
                IconButton({ editing = t }) { Icon(Icons.Rounded.Edit,"编辑任务") }
                IconButton({ removing = t }) { Icon(Icons.Rounded.Close,"删除任务",Modifier.size(18.dp),tint = colors.onSurfaceVariant) }
            }
        }
    }
    editing?.let { t -> TaskDetailsDialog(store,t) { editing = null } }
    removing?.let { t -> Confirm("删除任务？",t.title() + " 将从两端移除，已保存的专注记录仍会保留。",{ removing = null }) {
        store.edit { remove(t) }
    } }
}

@Composable private fun TaskFeedback(token: TaskDoneToken?, notice: String, undo: (TaskDoneToken) -> Unit) {
    if (token != null || notice.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.secondaryContainer)
            .padding(start = 12.dp,end = 4.dp),verticalAlignment = Alignment.CenterVertically) {
            val text = token?.let { "已完成：${it.title}" } ?: notice
            Text(text,Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 10.dp),
                color = colors.onSecondaryContainer,maxLines = 1,overflow = TextOverflow.Ellipsis)
            if (token != null) TextButton({ undo(token) }) { Text("撤销") }
        }
    }
}
@Composable fun HabitLine(store: Store, book: Book, h: Entry, timer: Timer, go: () -> Unit) {
    val p = book.progress(h,LocalDate.now().toString())
    val count = h.data.str("type") == "COUNT"
    val clock by timer.state.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Line(h.title())
            val value = if (count) "${p.count} / ${h.data.optInt("targetCount")} ${h.data.str("unit")}"
                else "${p.seconds / 60} / ${h.data.optInt("targetSeconds") / 60} 分钟"
            Quiet(value + when (p.status) { "COMPLETED" -> "  ·  已完成"; "SKIPPED" -> "  ·  已跳过"; else -> "" })
        }
        if (count) {
            IconButton({ store.edit { log(h.id,"COUNT",-1) } },enabled = p.count > 0) { Icon(Icons.Rounded.Remove,"减一次") }
            FilledTonalIconButton({ store.edit { log(h.id,"COUNT",1) } }) { Icon(Icons.Rounded.Add,"加一次") }
        } else FilledTonalIconButton({
            val target = h.data.getInt("targetSeconds")
            timer.start("HABIT",(target - p.seconds).takeIf { it > 0 } ?: target,null,h,null)
            go()
        },enabled = !clock.active) { Icon(Icons.Rounded.PlayArrow,"开始计时") }
    }
}
