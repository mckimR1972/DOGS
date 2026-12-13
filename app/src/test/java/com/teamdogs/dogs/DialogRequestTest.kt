package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import org.junit.Assert.*
import org.junit.Test

class DialogRequestTest {
    @Test fun failureStaysWithItsSentenceAndSuccessCloses() {
        val request = DialogRequest()
        var closed = 0
        val first = request.start { closed++ }
        assertTrue(request.saving); assertNull(request.error)
        first(LocalizedMessage("저장하지 못했어요.", "Could not save."))
        assertFalse(request.saving); assertEquals("저장하지 못했어요.", request.error?.korean); assertEquals(0, closed)
        val retry = request.start { closed++ }
        assertTrue(request.saving); assertNull(request.error)
        retry(null)
        assertFalse(request.saving); assertNull(request.error); assertEquals(1, closed)
    }

    @Test fun answerForAClosedOrReopenedDialogIsDropped() {
        val request = DialogRequest()
        var closed = 0
        val late = request.start { closed++ }
        request.reset() // closed while the request was out
        late(LocalizedMessage("늦게 도착한 실패", "Late failure"))
        assertNull(request.error); assertFalse(request.saving)
        val stale = request.start { closed++ }
        request.reset() // reopened
        val current = request.start { closed++ }
        stale(null)
        assertEquals(0, closed); assertTrue(request.saving)
        current(null)
        assertEquals(1, closed); assertFalse(request.saving)
    }

    @Test fun dogDialogClosesOnlyWhenTheServerListLostAnExistingDog() {
        val dogs = listOf(Dog(id = "a"), Dog(id = "b"))
        assertFalse(dogDialogGone(false, "a", dogs, serverConfirmed = true))
        assertTrue(dogDialogGone(false, "c", dogs, serverConfirmed = true))
        assertFalse(dogDialogGone(false, "c", dogs, serverConfirmed = false)) // cached list
        assertFalse(dogDialogGone(true, "c", dogs, serverConfirmed = true))   // still being added
    }
}
