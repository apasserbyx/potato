package com.potato.focus.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.unit.dp
import com.potato.focus.sync.PhoneSync
import com.potato.focus.ui.components.PotatoCard
import com.potato.focus.ui.theme.Potato
import com.potato.sync.fingerprint
import com.potato.sync.Overlap
import kotlinx.coroutines.awaitCancellation
import com.potato.sync.str
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SyncPanel(sync: PhoneSync) {
    val s by sync.state.collectAsState()
    val colors = Potato.palette
    var open by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }
    var address by remember(s.host) { mutableStateOf(s.host) }
    var code by remember(address,open) { mutableStateOf("") }
    var removal by remember { mutableStateOf<Pair<Overlap,String>?>(null) }
    var search by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(open,search,lifecycle) {
        if (open) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val stop = sync.discover()
            try { awaitCancellation() } finally { stop() }
        }
    }
    PotatoCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.paired) "电脑 · ${s.host}" else "连接 Windows 电脑",
                    Modifier.weight(1f),color = colors.ink,style = MaterialTheme.typography.titleMedium)
                TextButton({ open = !open }) { Text(if (open) "收起" else if (s.paired) "管理" else "配对") }
            }
            Text(s.status,color = colors.muted,style = MaterialTheme.typography.bodySmall)
            if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (open) {
                Text("在电脑「设备同步」开启服务。使用同一 Wi-Fi，或在手机打开「USB 网络共享」后选择电脑的 USB 网卡。",color = colors.muted)
                Text("发现的电脑",color = colors.ink,style = MaterialTheme.typography.titleSmall)
                if (s.nearby.isEmpty()) Text("还没发现？可直接输入电脑显示的 IP。",color = colors.muted)
                s.nearby.forEach { ip ->
                    OutlinedButton({ address = ip },enabled = !s.busy && ip != address) {
                        Text(if (ip == s.host && s.paired) "$ip · 已配对地址" else ip)
                    }
                }
                TextButton({ search++ },enabled = !s.busy) { Text("重新查找") }
                OutlinedTextField(address,{ address = it.trim() },Modifier.fillMaxWidth(),
                    label = { Text("电脑 IP 地址") },singleLine = true, enabled = !s.busy,
                    placeholder = { Text("例如 192.168.1.10") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (!s.paired) {
                    if (s.pin.isEmpty() || s.host != address) {
                        Button({ sync.probe(address) },enabled = !s.busy && address.isNotEmpty()) { Text("查看电脑指纹") }
                    } else {
                        Text("电脑指纹  " + fingerprint(s.pin),color = colors.ink)
                        OutlinedTextField(code,{ code = it.filter { digit -> digit in '0'..'9' }.take(6) },
                            label = { Text("电脑显示的 6 位配对码") },singleLine = true,enabled = !s.busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        Button({ sync.pair(address,code); code = "" },enabled = code.length == 6 && !s.busy) {
                            Text("指纹一致，确认配对")
                        }
                    }
                } else {
                    if (address != s.host) {
                        Text("只有指纹匹配才会更新，核验前仍使用原地址。",color = colors.muted)
                        Row {
                            TextButton({ sync.address(address) },enabled = !s.busy && address.isNotBlank()) { Text("校验并更新地址") }
                            TextButton({ address = s.host },enabled = !s.busy) { Text("取消") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("前台自动同步",Modifier.weight(1f),color = colors.ink)
                        Switch(s.enabled,{ sync.automatic(it) },enabled = !s.busy)
                    }
                    if (s.needsPreview && s.preview.isEmpty()) {
                        Button({ sync.sync() },enabled = !s.busy && address == s.host) { Text("核对两端数据") }
                    } else if (!s.needsPreview && address == s.host) Row {
                        Button({ sync.sync() },enabled = !s.busy) { Text("立即同步") }
                        TextButton({ sync.sync(full = true) },enabled = !s.busy) { Text("全量核对") }
                    }
                    if (s.preview.isNotEmpty() && address == s.host) {
                        Text(s.preview + "\n合并会传播删除标记，请先备份重要数据。",color = colors.ink)
                        Button({ sync.sync(full = true,confirm = true) },enabled = !s.busy) { Text("确认双向合并") }
                    }
                    Row {
                        TextButton({ history = !history }) { Text("同步历史") }
                        TextButton({ forget = true },enabled = !s.busy) { Text("解除配对",color = colors.danger) }
                    }
                    if (history) Text(s.history.ifEmpty { "尚无同步历史" },color = colors.muted)
                }
            }
            s.conflicts.firstOrNull()?.let { o ->
                val f = SimpleDateFormat("MM-dd HH:mm",Locale.CHINA)
                Text("待处理 ${s.conflicts.size} 组 · 重叠 ${o.seconds / 60} 分钟",color = colors.danger)
                listOf(o.first,o.second).forEachIndexed { i,r ->
                    Text("${i + 1}. " + f.format(r.data.getLong("startedAt")) + "  " +
                        r.data.str("taskTitle").ifEmpty { "专注" } + " · " + r.data.getInt("focusedSeconds") / 60 + " 分钟",color = colors.ink)
                }
                Row {
                    TextButton({ sync.resolve(o,"keep") },enabled = !s.busy) { Text("都保留") }
                    TextButton({ sync.resolve(o,"union") },enabled = !s.busy) { Text("统计去重") }
                }
                Row {
                    TextButton({ removal = o to "first" },enabled = !s.busy) { Text("仅保留第一条") }
                    TextButton({ removal = o to "second" },enabled = !s.busy) { Text("仅保留第二条") }
                }
            }
        }
    }
    removal?.let { (pair,choice) ->
        val discarded = if (choice == "first") pair.second else pair.first
        val start = SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(Date(discarded.data.getLong("startedAt")))
        AlertDialog(onDismissRequest = { removal = null },title = { Text("仅保留一条记录？") },
            text = { Text("将从两端删除 $start 开始的「" + discarded.data.str("taskTitle").ifBlank { "专注" } +
                "」及关联计时打卡。若只想扣除重叠时长，请选「统计去重」。") },
            dismissButton = { TextButton({ removal = null }) { Text("取消") } },
            confirmButton = { TextButton({ removal = null; sync.resolve(pair,choice) },
                enabled = !s.busy && s.conflicts.any { it.id == pair.id }) { Text("确认删除",color = colors.danger) } })
    }
    if (forget) AlertDialog(onDismissRequest = { forget = false },title = { Text("解除配对？") },
        text = { Text("保留两端已有数据。若电脑离线，请在电脑上也解除配对。") },
        dismissButton = { TextButton({ forget = false }) { Text("取消") } },
        confirmButton = { TextButton({ forget = false; sync.forget() }) { Text("解除配对") } })
}
