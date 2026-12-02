package com.teamdogs.dogs
import com.teamdogs.dogs.push.*
import org.junit.Assert.*
import org.junit.Test
class PushPolicyTest {
    private val data=mapOf("recipient_uid" to "alice","notification_id" to "notice","group_id" to "family","binding_id" to "session1","expires_at" to "610000")
    @Test fun currentSessionCanDisplayBeforeExpiry() {assertTrue(PushEnvelope.parse(data)!!.canDisplay("alice","alice","family","session1",true,10001))}
    @Test fun loggedOutAndSwitchedAccountsCannotDisplay() {
        val p=PushEnvelope.parse(data)!!
        assertFalse(p.canDisplay(null,"alice","family","session1",true,10001))
        assertFalse(p.canDisplay("bob","alice","family","session1",true,10001))
        assertFalse(p.canDisplay("alice",null,"family","session1",true,10001))
    }
    @Test fun OldBindingAndDepartedGroupRejected() {
        val p=PushEnvelope.parse(data)!!
        assertFalse(p.canDisplay("alice","alice","family","session2",true,10001))
        assertFalse(p.canDisplay("alice","alice","other","session1",true,10001))
    }
    @Test fun DisabledExpiredAndInvalidFutureMessagesRejected() {
        val p=PushEnvelope.parse(data)!!
        assertFalse(p.canDisplay("alice","alice","family","session1",false,10001))
        assertFalse(p.canDisplay("alice","alice","family","session1",true,610000))
        assertFalse(p.copy(expiresAt=9_999_999).canDisplay("alice","alice","family","session1",true,1))
    }
    @Test fun MalformedAndTraversalPayloadsRejected() {
        assertNull(PushEnvelope.parse(data-"binding_id"))
        assertNull(PushEnvelope.parse(data+("notification_id" to "../private")))
        assertNull(PushEnvelope.parse(data+("expires_at" to "forever")))
        assertNull(pushTarget("alice","../n"))
        assertEquals(PushTarget("alice","notice"),pushTarget("alice","notice"))
    }
}
