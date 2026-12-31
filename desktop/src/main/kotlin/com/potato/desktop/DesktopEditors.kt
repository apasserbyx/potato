package com.potato.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.potato.sync.Book
import com.potato.sync.Row
import com.potato.sync.obj
import com.potato.sync.str

internal enum class EditResult { SAVED, MISSING, CONFLICT }

internal fun Book.updateTaskDetails(original: Row, title: String, tag: String, estimate: Int): EditResult {
    require(original.kind == "tasks")
    require(title.isNotBlank() && (title.trim().length <= 120 || title == original.data.str("title")))
    require((tag.trim().length <= 25 || tag == original.data.str("tag")) && estimate in 1..20)
    val current = get("tasks", original.id)?.takeUnless { it.deleted } ?: return EditResult.MISSING
    val changes = obj()
    if (title.trim() != original.data.str("title")) changes.put("title", title.trim())
    if (tag.trim() != original.data.str("tag")) changes.put("tag", tag.trim())
    if (estimate != original.data.optInt("estimatePomodoros", 1)) changes.put("estimatePomodoros", estimate)
    for (key in changes.keys()) {
        if (current.versions.optString(key) != original.versions.optString(key) &&
            current.data.opt(key) != changes.opt(key)) return EditResult.CONFLICT
    }
    if (changes.length() > 0) write("tasks", original.id, changes)
    return EditResult.SAVED
}

internal fun Book.restoreArchivedHabit(original: Row): EditResult {
    require(original.kind == "habits")
    val current = get("habits", original.id)?.takeUnless { it.deleted } ?: return EditResult.MISSING
    if (current.data.isNull("archivedAt")) return EditResult.SAVED
    if (current.versions.optString("archivedAt") != original.versions.optString("archivedAt")) return EditResult.CONFLICT
    write("habits", original.id, obj("archivedAt" to null))
    return EditResult.SAVED
}

@Composable internal fun TaskDetailsDialog(store: Store, task: Row, dismiss: () -> Unit) {
    var title by remember(task.id) { mutableStateOf(task.data.str("title")) }
    var tag by remember(task.id) { mutableStateOf(task.data.str("tag")) }
    var estimate by remember(task.id) { mutableStateOf(task.data.optInt("estimatePomodoros", 1).toString()) }
    var result by remember(task.id) { mutableStateOf<EditResult?>(null) }
    val n = estimate.toIntOrNull()
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Heading("编辑任务") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(),
                    label = { Text("名称") }, singleLine = true)
                OutlinedTextField(tag, { tag = it.take(25) }, Modifier.fillMaxWidth(),
                    label = { Text("标签") }, singleLine = true)
                OutlinedTextField(estimate, { estimate = it.filter(Char::isDigit).take(2) }, Modifier.fillMaxWidth(),
                    label = { Text("预估土豆数（1–20）") }, singleLine = true)
                when (result) {
                    EditResult.MISSING -> Text("该任务已删除，没有保存。", color = colors.error)
                    EditResult.CONFLICT -> Text("同一项已在另一端修改。请关闭后重新打开编辑。", color = colors.error)
                    else -> Unit
                }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(if (result == null) "取消" else "关闭") } },
        confirmButton = {
            Button({
                val saved = store.edit { updateTaskDetails(task, title, tag, checkNotNull(n)) }
                if (saved == EditResult.SAVED) dismiss() else result = saved
            }, enabled = title.isNotBlank() && n != null && n in 1..20 && result == null) { Text("保存任务") }
        }
    )
}
