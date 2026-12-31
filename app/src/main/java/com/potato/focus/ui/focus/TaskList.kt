package com.potato.focus.ui.focus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.potato.focus.data.TaskItem
import com.potato.focus.ui.theme.Potato
import kotlinx.coroutines.delay

@Composable
internal fun TaskList(
    tasks: List<TaskItem>,
    selectedTaskId: Long,
    onSelect: (TaskItem?) -> Unit,
    onAdd: (String, Int, String) -> Unit,
    toggle: (TaskItem) -> Boolean,
    edit: (TaskItem, String, String, Int) -> Boolean,
    remove: (TaskItem) -> Unit
) {
    val palette = Potato.palette
    var title by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("工作") }
    var estimate by rememberSaveable { mutableIntStateOf(1) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var editor by remember { mutableStateOf<TaskItem?>(null) }
    var notice by remember { mutableStateOf("") }
    val count = tasks.count { it.completedAt != null }
    val progress = if (tasks.isEmpty()) 0f else count.toFloat() / tasks.size
    val visible = tasks.filter { (it.completedAt != null) == showDone }
    fun add() {
        if (title.isBlank()) return
        onAdd(title.trim(), estimate, tag)
        title = ""
        estimate = 1
        showDone = false
    }
    LaunchedEffect(notice) {
        if (notice.isNotEmpty()) { delay(3500); notice = "" }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 540.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
        item("progress") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("任务进度  $count / ${tasks.size}", Modifier.weight(1f), color = palette.ink)
                TextButton({ showDone = !showDone }) {
                    Text(if (showDone) "待办 ${tasks.size - count}" else "已完成 $count")
                }
            }
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp),
                color = palette.accent, trackColor = palette.accentSoft
            )
            if (notice.isNotEmpty()) Text(notice, color = palette.focus, modifier = Modifier.padding(top = 8.dp))
        }
        if (!showDone) item("create") {
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("输入任务…") }, shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                trailingIcon = {
                    IconButton(::add, enabled = title.isNotBlank()) { Icon(Icons.Rounded.Add, "添加任务") }
                })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("工作","学习","创作","生活").forEach { label ->
                    FilterChip(selected = tag == label, onClick = { tag = label }, label = {
                        Text(label, style = MaterialTheme.typography.labelMedium)
                    }, shape = RoundedCornerShape(20.dp), colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.focusSoft, selectedLabelColor = palette.focus))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ onSelect(null) }, Modifier.weight(1f)) { Text("不关联任务") }
                IconButton({ estimate-- }, enabled = estimate > 1) { Icon(Icons.Rounded.Remove, "减少预估") }
                Text("预计 $estimate 颗", color = palette.muted)
                IconButton({ estimate++ }, enabled = estimate < 20) { Icon(Icons.Rounded.Add, "增加预估") }
            }
        }
        items(visible, key = { it.syncId }) { task ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable(enabled = !showDone) { onSelect(task) }
                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!showDone) RadioButton(task.id == selectedTaskId, { onSelect(task) })
                Column(Modifier.weight(1f)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium, color = palette.ink,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${task.tag.ifBlank { "未分类" }}  ·  预计 ${task.estimatePomodoros} 颗",
                        style = MaterialTheme.typography.bodySmall, color = palette.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({
                    notice = when {
                        !toggle(task) -> "任务已在别处更新，请核对清单"
                        showDone -> "已放回待办"
                        else -> "已完成，可在「已完成」中撤回"
                    }
                }) {
                    Icon(if (showDone) Icons.Rounded.Undo else Icons.Rounded.Check,
                        if (showDone) "撤回完成" else "完成任务", tint = palette.accent)
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "任务选项", tint = palette.muted) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("编辑任务") }, { menu = false; editor = task })
                        DropdownMenuItem({ Text("删除任务", color = palette.danger) }, { menu = false; remove(task) })
                    }
                }
            }
        }
        if (visible.isEmpty()) item("empty") {
            Text(when {
                showDone -> "还没有完成的任务"
                tasks.isNotEmpty() -> "清单全部完成"
                else -> "还没有任务。先加一个，或者直接开始。"
            }, color = palette.muted, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
    editor?.let { task ->
        var name by remember { mutableStateOf(task.title) }
        var label by remember { mutableStateOf(task.tag) }
        var amount by remember { mutableStateOf(task.estimatePomodoros.toString()) }
        var changed by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { editor = null }, title = { Text("编辑任务") },
            containerColor = palette.surface,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it.take(120) }, label = { Text("任务名称") }, singleLine = true)
                    OutlinedTextField(label, { label = it.take(25) }, label = { Text("标签") }, singleLine = true)
                    OutlinedTextField(amount, { amount = it.filter(Char::isDigit).take(2) },
                        label = { Text("预估土豆数（1–20）") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    if (changed) Text("任务已删除或同一项已修改。请关闭后重新查看。", color = palette.danger)
                }
            },
            dismissButton = { TextButton({ editor = null }) { Text("取消") } },
            confirmButton = {
                Button({
                    if (edit(task, name, label, amount.toInt())) editor = null else changed = true
                }, enabled = !changed && name.isNotBlank() && (amount.toIntOrNull() ?: 0) in 1..20) { Text("保存任务") }
            })
    }
}
