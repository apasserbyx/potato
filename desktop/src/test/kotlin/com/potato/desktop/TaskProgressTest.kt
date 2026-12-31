package com.potato.desktop

import com.potato.sync.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TaskProgressTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun countIsGlobalAndExcludesTombstones() {
        val book = Book("test")
        assertEquals(TaskProgress(0,0),taskProgress(book.live("tasks")))
        assertFalse(TaskProgress(0,0).allDone)
        val a = book.addTask("A")
        val b = book.addTask("B")
        val c = book.addTask("C")
        assertEquals(0, taskProgress(book.live("tasks")).percent)
        val token = requireNotNull(book.setTaskDone(a,true))
        assertEquals(TaskProgress(1,3),taskProgress(book.live("tasks")))
        assertEquals(33,taskProgress(book.live("tasks")).percent)
        book.setTaskDone(b,true)
        book.setTaskDone(c,true)
        assertTrue(taskProgress(book.live("tasks")).allDone)
        assertTrue(book.undoTaskDone(token))
        assertEquals(TaskProgress(2,3),taskProgress(book.live("tasks")))
        book.remove(book.get("tasks",c.id)!!)
        assertEquals(TaskProgress(1,2),taskProgress(listOfNotNull(book.get("tasks",a.id),book.get("tasks",b.id),book.get("tasks",c.id))))
        assertEquals(50,taskProgress(book.live("tasks")).percent)
    }

    @Test fun completionUndoNeverOverwritesNewerCompletionOrResurrectsDeletion() {
        val book = Book("test")
        val a = book.addTask("First")
        val token = requireNotNull(book.setTaskDone(a,true))
        book.write("tasks",a.id,obj("title" to "renamed"))
        assertTrue(book.undoTaskDone(token))
        assertEquals("renamed",book.get("tasks",a.id)!!.title())
        assertNull(book.setTaskDone(a,true))
        val new = requireNotNull(book.setTaskDone(book.get("tasks",a.id)!!,true))
        assertFalse(book.undoTaskDone(token))
        book.remove(book.get("tasks",a.id)!!)
        assertFalse(book.undoTaskDone(new))
        assertTrue(book.get("tasks",a.id)!!.deleted)
    }

    @Test fun persistsAndUpdatesAfterRemoteRecordsMerge() {
        val id = Store(temp.root).use { store ->
            val a = store.edit { addTask("before restart") }
            store.edit { setTaskDone(a,true) }
            a.id
        }
        Store(temp.root).use { store ->
            assertEquals(TaskProgress(1,1),taskProgress(store.state.value.live("tasks")))
            val peer = Book("remote")
            val row = store.state.value.get("tasks",id)!!
            peer.load(1,row)
            peer.remove(row)
            store.edit { receive(peer.batch(0)) }
            assertEquals(TaskProgress(0,0),taskProgress(store.state.value.live("tasks")))
        }
    }

    @Test fun disablingFromEitherSourceDisablesAnimation() {
        assertTrue(shouldAnimateTasks(false,true))
        assertFalse(shouldAnimateTasks(true,true))
        assertFalse(shouldAnimateTasks(false,false))
        assertFalse(shouldAnimateTasks(true,false))
    }
}
