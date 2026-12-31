package com.potato.desktop

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.potato.sync.Book
import com.potato.sync.Row
import com.potato.sync.obj
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.delay

internal data class TaskProgress(val done: Int, val total: Int) {
    val percent: Int get() = if (total == 0) 0 else (done * 100L / total).toInt()
    val ratio: Float get() = if (total == 0) 0f else done.toFloat() / total
    val allDone: Boolean get() = total > 0 && done == total
}

internal fun taskProgress(rows: Iterable<Row>): TaskProgress {
    val active = rows.filter { it.kind == "tasks" && !it.deleted }
    return TaskProgress(active.count { !it.data.isNull("completedAt") },active.size)
}

internal data class TaskDoneToken(val id: String, val title: String, val completionVersion: String)

/** Narrow write preserves the same task identity and any concurrent edits to other fields. */
internal fun Book.setTaskDone(original: Row, done: Boolean): TaskDoneToken? {
    val current = get("tasks",original.id)?.takeUnless { it.deleted } ?: return null
    if ((!current.data.isNull("completedAt")) == done) return null
    if (current.versions.optString("completedAt") != original.versions.optString("completedAt")) return null
    val row = write("tasks",current.id,obj("completedAt" to if (done) System.currentTimeMillis() else null))
    return TaskDoneToken(row.id,row.title(),row.versions.getString("completedAt"))
}

internal fun Book.undoTaskDone(token: TaskDoneToken): Boolean {
    val current = get("tasks",token.id)?.takeUnless { it.deleted } ?: return false
    if (current.data.isNull("completedAt") || current.versions.optString("completedAt") != token.completionVersion) return false
    write("tasks",token.id,obj("completedAt" to null))
    return true
}

internal interface MotionSystem : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, value: Int, target: IntByReference, flags: Int): Boolean
}
private val windowsMotion by lazy {
    if (!System.getProperty("os.name").startsWith("Windows")) null
    else runCatching { Native.load("user32",MotionSystem::class.java) }.getOrNull()
}
private fun systemAllowsAnimation(): Boolean = runCatching {
    val result = IntByReference()
    if (windowsMotion?.SystemParametersInfoW(0x1042,0,result,0) == true) result.value != 0 else true
}.getOrDefault(true)

internal fun shouldAnimateTasks(reduceLocally: Boolean, systemAllowsMotion: Boolean) =
    !reduceLocally && systemAllowsMotion

@Composable internal fun rememberTaskAnimation(store: Store): Boolean {
    var systemAllows by remember { mutableStateOf(systemAllowsAnimation()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            systemAllows = systemAllowsAnimation()
        }
    }
    val reduce = remember(store) { store.value("reduceTaskAnimation") == "yes" }
    return shouldAnimateTasks(reduce,systemAllows)
}

@Composable internal fun TaskProgressPanel(progress: TaskProgress, animated: Boolean) {
    val ratio = if (animated) {
        val value by animateFloatAsState(progress.ratio,tween(260,easing = FastOutSlowInEasing),label = "Task progress")
        value
    } else progress.ratio
    val counter = "${progress.done} / ${progress.total} · ${progress.percent}%"
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Line("任务进度",Modifier.weight(1f))
            Text(counter,Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.secondary,fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).clearAndSetSemantics {
                progressBarRangeInfo = ProgressBarRangeInfo(progress.ratio,0f..1f)
                stateDescription = "已完成 ${progress.done} 项，共 ${progress.total} 项"
            }, color = colors.secondary, trackColor = colors.surfaceVariant)
        Quiet(when {
            progress.total == 0 -> "还没有任务"
            progress.allDone -> "清单全部完成"
            else -> "还有 ${progress.total - progress.done} 项待办"
        })
    }
}
