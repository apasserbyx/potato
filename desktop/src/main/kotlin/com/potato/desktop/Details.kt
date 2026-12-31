package com.potato.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.potato.sync.*
import com.potato.sync.Row as Entry
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable fun Page(body: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),content = body)

@Composable private fun Field(name: String, value: String, modifier: Modifier = Modifier,
                              numeric: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(value,{ update(if (numeric) it.filter(Char::isDigit).take(4) else it.take(80)) },
        modifier,label = { Text(name) },singleLine = true,shape = RoundedCornerShape(14.dp))
}
@Composable private fun Check(name: String, value: Boolean, update: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(value,update); Line(name) }
}
@Composable fun HabitsPage(store: Store, book: Book, timer: Timer, go: () -> Unit) {
    var edit by remember { mutableStateOf<Entry?>(null) }
    var form by remember { mutableStateOf(false) }
    var archive by remember { mutableStateOf<Entry?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<String?>(null) }
    var restoreMessage by remember { mutableStateOf("") }
    val today = LocalDate.now()
    Page {
        Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading(if (form) if (edit == null) "添加习惯" else "编辑习惯" else "习惯计划")
                Spacer(Modifier.weight(1f))
                TextButton({ edit = null; form = !form }) { Text(if (form) "取消" else "＋ 添加习惯") }
            }
            if (form) key(edit?.id) {
                val h = edit?.data
                var name by remember { mutableStateOf(h?.str("name").orEmpty()) }
                var count by remember { mutableStateOf(h?.str("type") != "TIMED") }
                var target by remember { mutableStateOf(if (h == null) "1" else if (count)
                    h.getInt("targetCount").toString() else (h.getInt("targetSeconds") / 60).toString()) }
                var unit by remember { mutableStateOf(h?.str("unit") ?: "次") }
                var mask by remember { mutableIntStateOf(h?.optInt("weekdaysMask") ?: 127) }
                val originalReminder = Reminder.read(h)
                var schedule by remember { mutableStateOf(originalReminder) }
                val originalTime = h?.optInt("reminderMinutes",-1)?.takeIf { it in 0..1439 }?.let(::hm) ?: "09:00"
                var reminder by remember { mutableStateOf(originalTime) }
                var conflict by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segment("次数",count) { count = true }
                    Segment("计时",!count) { count = false }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("习惯名称",name,Modifier.weight(1f)) { name = it }
                    Field(if (count) "目标次数" else "分钟",target,Modifier.width(104.dp),true) { target = it }
                    if (count) Field("单位",unit,Modifier.width(90.dp)) { unit = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    "一二三四五六日".forEachIndexed { i,ch ->
                        val bit = 1 shl i
                        Segment(ch.toString(),mask and bit != 0) { mask = mask xor bit }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Line("提醒")
                    Reminder.entries.forEach { option ->
                        Segment(option.label,option == schedule) { schedule = option }
                    }
                }
                if (schedule != Reminder.NONE && store.value("remind") != "yes")
                    Quiet("若要在电脑上收到提醒，请在「设置 → 习惯提醒」中开启。")
                if (conflict) Text("习惯已在另一端更改。请取消后重新编辑。",color = colors.error)
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (schedule == Reminder.INDEPENDENT) {
                        Field("独立提醒 HH:mm",reminder,Modifier.width(180.dp)) { reminder = it.take(5) }
                    } else if (schedule != Reminder.NONE) {
                        Quiet(schedule.minutes(book,null)?.let { "按${schedule.label}设置，在 ${hm(it)} 提醒" }
                            ?: "该时段已关闭，可在「设置」开启")
                    }
                    Spacer(Modifier.weight(1f))
                    val n = target.toIntOrNull() ?: 0
                    Button({
                        val original = edit
                        val saved = store.edit {
                            if (original != null && get("habits",original.id) != original) return@edit false
                            val row = original ?: addHabit(name.trim(),count,n,unit)
                            val fields = obj("name" to name.trim(),"type" to if (count) "COUNT" else "TIMED",
                                "weekdaysMask" to mask,"unit" to unit, "targetCount" to if (count) n else 0,
                                "targetSeconds" to if (count) 0 else n * 60)
                            if (original == null || schedule != originalReminder ||
                                (schedule == Reminder.INDEPENDENT && reminder != originalTime)) {
                                schedule.applyTo(fields,parseTime(reminder))
                            }
                            write("habits",row.id,fields)
                            true
                        }
                        if (saved) { form = false; edit = null } else conflict = true
                    },enabled = !conflict && n in 1..(if (count) 9999 else 1440) && mask != 0 && name.isNotBlank() &&
                        (schedule != Reminder.INDEPENDENT || parseTime(reminder) != null)) { Text("保存习惯") }
                }
            } else if (book.activeHabits().isEmpty()) Quiet("先添加一个小目标。你也可以在「设备同步」中导入手机上的习惯。")
        }
        val groups = remember(book) { book.live("events").groupBy { it.data.str("habitSyncId") to it.data.str("date") } }
        val archived = book.live("habits").filterNot { it.data.isNull("archivedAt") }
            .sortedByDescending { it.data.optLong("archivedAt") }
        book.activeHabits().forEach { h ->
            Panel(Modifier.fillMaxWidth()) {
                HabitLine(store,book,h,timer,go)
                val days = (0..29).map { today.minusDays(it.toLong()) }.reversed()
                val complete = days.map { date ->
                    book.progress(h,date.toString(),groups[h.id to date.toString()].orEmpty()).status == "COMPLETED"
                }
                val streak = remember(book,h.id,today) {
                    var date = today
                    var count = 0
                    val created = day(h.data.getLong("createdAt"))
                    while (date >= created && date >= today.minusDays(3660)) {
                        if (h.scheduled(date)) {
                            val progress = book.progress(h,date.toString(),groups[h.id to date.toString()].orEmpty())
                            if (progress.status == "COMPLETED") count++
                            else if (progress.status != "SKIPPED" && date != today) break
                        }
                        date = date.minusDays(1)
                    }
                    count
                }
                val schedule = Reminder.read(h.data)
                val at = schedule.minutes(book,h.data.optInt("reminderMinutes",-1))
                val label = if (schedule == Reminder.NONE) "" else "  ·  ${schedule.label} ${at?.let(::hm) ?: "已关闭"}"
                Quiet("最近 30 天  ·  完成 ${complete.count { it }} 天  ·  连续 $streak 天$label")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    complete.forEach { done -> Box(Modifier.weight(1f).height(18.dp).clip(RoundedCornerShape(4.dp))
                        .background(if (done) colors.secondary else colors.surfaceVariant)) }
                }
                Row {
                    TextButton({ store.edit { log(h.id,"DONE") } }) { Text("标记完成") }
                    TextButton({ store.edit { log(h.id,"SKIP") } }) { Text("今天跳过") }
                    Spacer(Modifier.weight(1f))
                    TextButton({ history = h.id }) { Text("历史") }
                    TextButton({ edit = h; form = true }) { Text("编辑") }
                    TextButton({ archive = h }) { Text("归档") }
                }
            }
        }
        if (archived.isNotEmpty() || restoreMessage.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading("已归档 ${archived.size}")
                Spacer(Modifier.weight(1f))
                if (archived.isNotEmpty()) TextButton({ showArchived = !showArchived }) {
                    Text(if (showArchived) "收起" else "查看已归档")
                }
            }
            if (restoreMessage.isNotEmpty()) Quiet(restoreMessage)
            if (showArchived) archived.forEach { h ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Line(h.title(), Modifier.weight(1f))
                    TextButton({ history = h.id }) { Text("历史") }
                    TextButton({
                        restoreMessage = when (store.edit { restoreArchivedHabit(h) }) {
                            EditResult.SAVED -> "已恢复「${h.title()}」，历史打卡仍在。"
                            EditResult.MISSING -> "该习惯已删除，没有恢复。"
                            EditResult.CONFLICT -> "归档状态已在另一端变化，请核对列表后再试。"
                        }
                    }) { Text("恢复") }
                }
            }
        }
    }
    history?.let { id ->
        val h = book.get("habits",id)?.takeUnless { it.deleted }
        HabitHistoryDialog(book,h) { history = null }
    }
    archive?.let { h -> Confirm("归档习惯？",h.title() + " 将从两端隐藏，历史打卡保留。",{ archive = null }) {
        store.edit { write("habits",h.id,obj("archivedAt" to System.currentTimeMillis())) }
    } }
}

@Composable private fun HabitHistoryDialog(book: Book, habit: Entry?, dismiss: () -> Unit) {
    val entries = remember(book,habit?.id) {
        if (habit == null) emptyMap() else book.live("events")
            .filter { it.data.str("habitSyncId") == habit.id }.groupBy { it.data.str("date") }
    }
    AlertDialog(onDismissRequest = dismiss,title = { Heading(habit?.title()?.plus(" · 打卡历史") ?: "打卡历史") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (entries.isEmpty()) Quiet(if (habit == null) "该习惯已删除。" else "还没有打卡记录。")
                else if (habit != null) {
                    Quiet("最近 7 个有记录的日期")
                    entries.keys.sortedDescending().take(7).forEach { date ->
                        val progress = book.progress(habit,date,entries.getValue(date))
                        val value = if (habit.data.str("type") == "COUNT")
                            "${progress.count} ${habit.data.str("unit").ifBlank { "次" }}"
                        else duration(progress.seconds.toLong())
                        val status = when (progress.status) {
                            "COMPLETED" -> "已完成"
                            "SKIPPED" -> "已跳过"
                            else -> "未完成"
                        }
                        Quiet("$date  ·  $value  ·  $status")
                    }
                }
            }
        },confirmButton = { TextButton(dismiss) { Text("关闭") } })
}

private fun stamp(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MM-dd  HH:mm"))
@Composable fun StatsPage(store: Store, book: Book) {
    var n by remember { mutableIntStateOf(7) }
    val today = LocalDate.now()
    val days = (0 until n).map { today.minusDays(it.toLong()) }.reversed()
    val rows = book.focus().filter { day(it.data.getLong("startedAt")) in days }.sortedByDescending { it.data.getLong("startedAt") }
    val minus = remember(book) { book.deductions() }
    fun time(t: Entry) = t.data.getInt("focusedSeconds") - (minus[t.id] ?: 0)
    val totals = rows.groupBy { day(it.data.getLong("startedAt")) }.mapValues { it.value.sumOf(::time) }
    val max = totals.values.maxOrNull()?.coerceAtLeast(1) ?: 1
    var remove by remember { mutableStateOf<Entry?>(null) }
    Page {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1,7,30).forEach { i -> Segment(if (i == 1) "今天" else "近 $i 天",n == i) { n = i } }
        }
        Panel(Modifier.fillMaxWidth()) {
            Text("${rows.sumOf(::time) / 60} 分钟",fontSize = 34.sp,fontWeight = FontWeight.Bold,color = colors.primary)
            Quiet("${rows.size} 条专注  ·  ${rows.count { it.data.str("mode") == "FOCUS" && it.data.str("status") == "COMPLETED" }} 个土豆")
            if (n > 1) Row(Modifier.height(154.dp),horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                days.forEach { date ->
                    val v = totals[date] ?: 0
                    Column(Modifier.weight(1f).fillMaxHeight(),horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom) {
                        if (n == 7 && v > 0) Quiet((v / 60).toString())
                        Box(Modifier.fillMaxWidth(0.76f).height((3 + v * 102f / max).dp)
                            .clip(RoundedCornerShape(6.dp)).background(if (v == 0) colors.surfaceVariant else colors.primary))
                        Quiet(if (n == 7 || date.dayOfMonth % 5 == 0) date.dayOfMonth.toString() else " ")
                    }
                }
            }
            rows.groupBy { it.data.str("tag").ifEmpty { "未分类" } }.forEach { (tag,list) ->
                Line("$tag   ·   ${list.sumOf(::time) / 60} 分钟")
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Heading("专注明细")
            if (rows.isEmpty()) Quiet("这段时间还没有专注记录。")
            rows.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Quiet(stamp(r.data.getLong("startedAt")))
                    Line(r.title(),Modifier.weight(1f))
                    Line(duration(time(r).toLong()))
                    TextButton({ remove = r }) { Text("删除") }
                }
            }
        }
    }
    remove?.let { r -> Confirm("删除专注记录？","删除会同步至手机，不能撤销。",{ remove = null }) { store.edit { remove(r) } } }
}

private fun hm(value: Int) = "%02d:%02d".format(value / 60,value % 60)
private fun parseTime(value: String) = runCatching { LocalTime.parse(value).toSecondOfDay() / 60 }.getOrNull()

@Composable private fun SoundPanel(store: Store, habitsEnabled: Boolean) {
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<Alert?>(null) }
    var failed by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(store.value("followPresetSound") != "no") }
    Panel(Modifier.fillMaxWidth()) {
        Heading("声音提醒")
        Quiet("仅在这台电脑上生效，最小化到托盘后仍会响铃。")
        Alert.entries.forEach { alert ->
            var tone by remember(alert) { mutableStateOf(alert.selected(store)) }
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Line(alert.label,Modifier.width(80.dp))
                Tone.entries.forEach { item ->
                    FilterChip(selected = tone == item, onClick = {
                        store.set(alert.key,item.name)
                        tone = item
                        failed = false
                    },label = { Text(item.label) })
                }
                Spacer(Modifier.weight(1f))
                TextButton({
                    val sample = tone
                    playing = alert
                    scope.launch {
                        try { failed = !Speaker.play(sample) } finally { playing = null }
                    }
                },enabled = playing == null && tone != Tone.OFF) {
                    Text(if (playing == alert) "播放中" else "试听")
                }
            }
        }
        Check("遵循专注节奏中的静音设置",follow) {
            store.set("followPresetSound",if (it) "yes" else "no")
            follow = it
        }
        if (!habitsEnabled) Quiet("习惯提醒尚未开启，可在下方「习惯提醒」中启用。")
        if (failed) Text("提示音播放失败，请检查 Windows 音频输出设备。",color = colors.error)
    }
}

@Composable fun Preferences(store: Store, book: Book) {
    var goal by remember(book.pref("daily_goal_minutes")) { mutableStateOf(book.pref("daily_goal_minutes")) }
    var notify by remember { mutableStateOf(store.value("remind") == "yes") }
    var reduceTaskAnimation by remember { mutableStateOf(store.value("reduceTaskAnimation") == "yes") }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var adding by remember { mutableStateOf(false) }
    Page {
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Heading("关于 Potato")
                Spacer(Modifier.weight(1f))
                Line("当前版本 ${DesktopRelease.version}")
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Heading("界面动作")
            Check("减少任务动画",reduceTaskAnimation) {
                reduceTaskAnimation = it
                store.set("reduceTaskAnimation",if (it) "yes" else "no")
            }
            Quiet("Windows 关闭动画效果时，这里也不会播放任务动画。")
        }
        SoundPanel(store,notify)
        Panel(Modifier.fillMaxWidth()) {
            Heading("每日目标")
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("分钟 · 15 至 720",goal,numeric = true) { goal = it }
                Button({ store.edit { setPref("daily_goal_minutes",goal.toInt().toString()) } },
                    enabled = (goal.toIntOrNull() ?: 0) in 15..720 && goal != book.pref("daily_goal_minutes")) { Text("保存") }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Heading("专注节奏")
            if (book.live("presets").isEmpty()) Quiet("默认使用经典 25/5，配对后沿用手机上的节奏。")
            book.live("presets").forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Line(p.title() + " · ${p.data.optInt("focusMin")} 分钟",Modifier.weight(1f))
                    TextButton({ edit = p; adding = true }) { Text("编辑") }
                    if (p.id == book.defaultPreset()?.id) Quiet("默认") else TextButton({
                        store.edit {
                            live("presets").forEach { write("presets",it.id,obj("isDefault" to (p.id == it.id))) }
                        }
                        store.set("preset",p.id)
                    }) { Text("设为默认") }
                }
            }
            if (!adding) OutlinedButton({ edit = null; adding = true }) { Text("＋ 添加节奏") }
            else key(edit?.id) {
                val p = edit?.data
                var name by remember { mutableStateOf(p?.str("name") ?: "") }
                var focus by remember { mutableStateOf(p?.getInt("focusMin")?.toString() ?: "25") }
                var short by remember { mutableStateOf(p?.getInt("shortBreakMin")?.toString() ?: "5") }
                var long by remember { mutableStateOf(p?.getInt("longBreakMin")?.toString() ?: "15") }
                var every by remember { mutableStateOf(p?.getInt("longBreakEvery")?.toString() ?: "4") }
                var auto by remember { mutableStateOf(p?.optBoolean("autoStartBreak") ?: true) }
                Field("名称",name) { name = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("专注分钟",focus,Modifier.weight(1f),true) { focus = it }
                    Field("短休分钟",short,Modifier.weight(1f),true) { short = it }
                    Field("长休分钟",long,Modifier.weight(1f),true) { long = it }
                    Field("间隔轮数",every,Modifier.weight(1f),true) { every = it }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Check("自动开始休息",auto) { auto = it }
                    Spacer(Modifier.weight(1f))
                    TextButton({ adding = false }) { Text("取消") }
                    Button({
                        store.edit {
                            write("presets",edit?.id ?: uid(),obj("name" to name,"focusMin" to focus.toInt(),
                                "shortBreakMin" to short.toInt(),"longBreakMin" to long.toInt(),
                                "longBreakEvery" to every.toInt(),"autoStartBreak" to auto,
                                "autoStartFocus" to (p?.optBoolean("autoStartFocus") ?: false),"sound" to (p?.optBoolean("sound") ?: true),
                                "isDefault" to (p?.optBoolean("isDefault") ?: live("presets").isEmpty()),
                                "sortOrder" to (p?.optInt("sortOrder") ?: live("presets").size),"deletedAt" to null))
                        }
                        adding = false
                    },enabled = name.isNotBlank() && listOf(focus,short,long).all { (it.toIntOrNull() ?: 0) in 1..240 }
                        && (every.toIntOrNull() ?: 0) in 1..20) { Text("保存") }
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Heading("习惯提醒")
            Check("在这台电脑上提醒我",notify) { notify = it; store.set("remind",if (it) "yes" else "no") }
            listOf("morning" to "早间","afternoon" to "午间","evening" to "晚间").forEach { (slot,label) ->
                val key = "habit_${slot}_minutes"
                val enabled = "habit_${slot}_enabled"
                var text by remember(book.pref(key)) { mutableStateOf(hm(book.pref(key).toInt())) }
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Check(label,book.pref(enabled).toBoolean()) { store.edit { setPref(enabled,it.toString()) } }
                    Field("HH:mm",text,Modifier.width(140.dp)) { text = it.take(5) }
                    TextButton({ store.edit { setPref(key,parseTime(text)!!.toString()) } },
                        enabled = parseTime(text) != null && parseTime(text).toString() != book.pref(key)) { Text("保存时间") }
                }
            }
        }
    }
}

@Composable fun Connections(store: Store, book: Book, server: LanServer, s: LanState, now: Long) {
    var networks by remember { mutableStateOf<List<SyncNetwork>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var showVirtual by remember { mutableStateOf(false) }
    var removal by remember { mutableStateOf<Pair<Overlap,String>?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var revoke by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh,s.ip) {
        while (true) {
            networks = withContext(Dispatchers.IO) { runCatching { syncNetworks() }.getOrNull() }
            delay(5000)
        }
    }
    val available = networks.orEmpty()
    val current = available.firstOrNull { it.ip == s.ip }
    Page {
        Panel(Modifier.fillMaxWidth()) {
            Heading(if (s.peer.isEmpty()) "连接 Android 手机" else s.peer)
            Quiet(s.status)
            if (s.ip.isEmpty()) {
                Quiet("同一 Wi-Fi 下选择电脑的局域网地址。用数据线时，先在手机上打开「USB 网络共享」，无需 USB 调试。")
                if (networks == null) Quiet("正在查找可用网卡…")
                else if (available.none { it.kind != NetworkKind.VIRTUAL })
                    Quiet("没有找到常用网卡。请连接 Wi-Fi 或打开手机 USB 网络共享。")
                available.filter { showVirtual || it.kind != NetworkKind.VIRTUAL }.forEach { network ->
                    val ip = network.ip
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Line("${network.kind.label}    $ip")
                        Quiet(network.name)
                    }
                    Button({
                    busy = true; error = ""
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { server.start(ip) } }
                            .onFailure { error = "无法开启同步，请刷新网络并确认端口 $PORT 可用" }
                        busy = false
                    }
                    },enabled = !busy) { Text("开启同步") }
                    }
                }
                Row {
                    TextButton({ refresh++ }) { Text("刷新网络") }
                    if (available.any { it.kind == NetworkKind.VIRTUAL })
                        TextButton({ showVirtual = !showVirtual }) { Text(if (showVirtual) "隐藏虚拟网卡" else "显示虚拟网卡") }
                }
                Quiet("只在信任的网络中开启同步。手机主动连接电脑，自动发现失败时可手填地址。")
                if (error.isNotEmpty()) Text(error,color = colors.error)
            } else {
                Line("${current?.kind?.label ?: "电脑地址"}   ${s.ip}    ·    端口 $PORT")
                if (networks != null && current == null)
                    Text("此地址已断开。请关闭同步后重新选择网卡，再在手机上校验新地址。",color = colors.error)
                if (current?.kind == NetworkKind.VIRTUAL)
                    Text("正在使用虚拟网卡。USB 连接请选择手机网络共享网卡。",color = colors.error)
                if (current?.kind != NetworkKind.USB && available.any { it.kind == NetworkKind.USB })
                    Quiet("已检测到 USB 网络共享。如要用数据线，请先关闭当前同步，再选择 USB 地址。")
                Line("证书指纹   ${fingerprint(s.pin)}")
                if (s.peer.isEmpty()) {
                    if (s.code.isNotEmpty() && s.expires > now) {
                        Text(s.code.chunked(3).joinToString("  "),fontSize = 44.sp,fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,color = colors.primary)
                        Quiet("剩余 ${duration((s.expires-now) / 1000)}  ·  手机打开「设置 → 设备同步」，核对指纹后输入配对码。")
                    } else Button({ server.openPairing() },enabled = current != null) { Text("生成一次性配对码") }
                } else Quiet("首次配对后，请在手机确认双向合并。地址变化时，在手机「管理」中校验并更新地址，无需重新配对。")
                OutlinedButton({ server.stop() }) { Text("关闭同步 / 更换网卡") }
            }
            if (s.peer.isNotEmpty()) TextButton({ revoke = true }) { Text("解除配对",color = colors.error) }
        }
        remember(book) { book.pending() }.forEach { item ->
            Panel(Modifier.fillMaxWidth()) {
                Heading("时间重叠 · ${item.seconds / 60} 分钟")
                listOf(item.first,item.second).forEachIndexed { i,r ->
                    Line("${i + 1}.  ${r.title()}   ·   " + stamp(r.data.getLong("startedAt")) +
                        "   ·   ${r.data.getInt("focusedSeconds") / 60} 分钟")
                }
                Row {
                    listOf("keep" to "保留两条","union" to "统计去重","first" to "只保留第一条","second" to "只保留第二条")
                        .forEach { (code,label) -> TextButton({
                            if (code == "first" || code == "second") removal = item to code
                            else store.edit { resolve(item,code) }
                        }) { Text(label) } }
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Heading("同步历史")
            Quiet(s.history.ifBlank { "尚未交换数据。所有记录都保存在本机。" })
        }
    }
    removal?.let { (overlap,choice) ->
        val discarded = if (choice == "first") overlap.second else overlap.first
        Confirm("仅保留一条记录？","将从两端删除「${discarded.title()}」的 ${stamp(discarded.data.getLong("startedAt"))} 记录及关联计时打卡。若只想扣除重叠时长，请选「统计去重」。",{ removal = null }) {
            store.edit { resolve(overlap,choice) }
        }
    }
    if (revoke) Confirm("解除配对？","将立即停止接受此手机的同步请求，两台设备上的数据都保留。",{ revoke = false }) {
        server.revoke()
    }
}
