package com.potato.desktop

import com.potato.sync.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class EditorTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun taskEditsPreserveIdentityCompletionAndUnchangedRemoteFields() {
        val root = temp.newFolder()
        var id = ""
        Store(root).use { store ->
            val original = store.edit { addTask("Draft", "old", 2) }
            id = original.id
            store.edit {
                write("tasks", id, obj("completedAt" to 42L, "tag" to "remote"))
                check(updateTaskDetails(original, " Reviewed ", "old", 4) == EditResult.SAVED)
            }
        }
        Store(root).use { store ->
            val row = store.state.value.live("tasks").single()
            check(row.id == id && row.data.str("title") == "Reviewed" && row.data.str("tag") == "remote")
            check(row.data.getInt("estimatePomodoros") == 4 && row.data.getLong("completedAt") == 42L)
        }
    }

    @Test fun conflictingOrDeletedTaskDoesNotCreateAWrite() {
        Store(temp.newFolder()).use { store ->
            store.edit {
                val original = addTask("Draft", "old", 2)
                write("tasks", original.id, obj("title" to "remote"))
                val before = cursor
                check(updateTaskDetails(original, "local", "new", 2) == EditResult.CONFLICT)
                check(cursor == before && get("tasks", original.id)?.data?.str("tag") == "old")
                remove(original)
                val deleted = cursor
                check(updateTaskDetails(original, "changed", "old", 2) == EditResult.MISSING)
                check(cursor == deleted && live("tasks").isEmpty())
            }
        }
    }

    @Test fun restoreRetainsOriginalHabitAndPastCheckins() {
        val root = temp.newFolder()
        val date = LocalDate.of(2026, 12, 18)
        var id = ""
        Store(root).use { store ->
            store.edit {
                val habit = addHabit("Read", true, 2)
                id = habit.id
                log(id, "COUNT", count = 2, date = date)
                val archived = write("habits", id, obj("archivedAt" to 42L))
                check(activeHabits().isEmpty())
                write("habits", id, obj("name" to "Reading"))
                check(restoreArchivedHabit(archived) == EditResult.SAVED)
                val before = cursor
                check(restoreArchivedHabit(archived) == EditResult.SAVED && cursor == before)
                remove(archived)
                check(restoreArchivedHabit(archived) == EditResult.MISSING)
                check(activeHabits().isEmpty())
            }
            store.edit {
                val h = addHabit("History", true, 2)
                id = h.id
                log(id, "COUNT", count = 2, date = date)
                val archived = write("habits", id, obj("archivedAt" to 42L))
                check(restoreArchivedHabit(archived) == EditResult.SAVED)
            }
        }
        Store(root).use { store ->
            val book = store.state.value
            val row = book.activeHabits().single()
            check(row.id == id && book.progress(row, date.toString()).status == "COMPLETED")
        }
    }
}
