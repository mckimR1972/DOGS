package com.teamdogs.dogs

import com.teamdogs.dogs.group.normalizeInviteCode
import com.teamdogs.dogs.group.validOptionalTime
import com.teamdogs.dogs.group.validateGroupSetup
import com.teamdogs.dogs.prototype.CareState
import com.teamdogs.dogs.prototype.CareTask
import com.teamdogs.dogs.prototype.Pet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Input rules checked on the device before anything is sent to the server. */
class GroupInputRulesTest {
    @Test fun inviteCodeIgnoresCaseSpacesAndDashes() {
        assertEquals("ABCD2345", normalizeInviteCode("abcd2345"))
        assertEquals("ABCD2345", normalizeInviteCode("ABCD-2345"))
        assertEquals("ABCD2345", normalizeInviteCode(" ab cd-23 45 "))
        assertEquals("ABCD2345", normalizeInviteCode("ab\tcd\n2345"))
        assertEquals("", normalizeInviteCode(" - "))
    }

    @Test fun inviteCodeKeepsOtherCharactersForServerValidation() {
        // Only formatting is removed; anything else is left for the server to reject.
        assertEquals("AB_CD.12", normalizeInviteCode("ab_cd.12"))
        assertEquals("ÄBC", normalizeInviteCode("äbc"))
    }

    @Test fun optionalTimeAcceptsBlankAndTwentyFourHourClock() {
        assertTrue(validOptionalTime(""))
        assertTrue(validOptionalTime("00:00"))
        assertTrue(validOptionalTime("07:30"))
        assertTrue(validOptionalTime("19:05"))
        assertTrue(validOptionalTime("23:59"))
    }

    @Test fun optionalTimeRejectsOutOfRangeOrLooseFormats() {
        assertFalse(validOptionalTime("24:00"))
        assertFalse(validOptionalTime("12:60"))
        assertFalse(validOptionalTime("7:30"))
        assertFalse(validOptionalTime("07:3"))
        assertFalse(validOptionalTime("07-30"))
        assertFalse(validOptionalTime(" 07:30"))
        assertFalse(validOptionalTime("07:30 "))
        assertFalse(validOptionalTime("오전 7:30"))
    }

    private val pet = Pet("kong", "콩이")
    private val task = CareTask("walk", "산책", "19:00", "kong")
    private val valid = CareState(ready = true, nickname = "민지", groupName = "우리집", pets = listOf(pet), tasks = listOf(task))

    private fun rejects(state: CareState) {
        assertThrows(IllegalArgumentException::class.java) { validateGroupSetup(state) }
    }

    @Test fun completeSetupPasses() {
        validateGroupSetup(valid)
        validateGroupSetup(valid.copy(tasks = emptyList()))
        validateGroupSetup(valid.copy(tasks = listOf(task.copy(time = ""))))
        validateGroupSetup(valid.copy(nickname = "가".repeat(20), groupName = "나".repeat(30)))
    }

    @Test fun setupNeedsAFinishedFormWithNamesInRange() {
        rejects(valid.copy(ready = false))
        rejects(valid.copy(nickname = " "))
        rejects(valid.copy(nickname = "가".repeat(21)))
        rejects(valid.copy(groupName = ""))
        rejects(valid.copy(groupName = "나".repeat(31)))
    }

    @Test fun setupNeedsBetweenOneAndTwentyDistinctPets() {
        rejects(valid.copy(pets = emptyList(), tasks = emptyList()))
        rejects(valid.copy(pets = (1..21).map { Pet("p$it", "반려견$it") }, tasks = emptyList()))
        rejects(valid.copy(pets = listOf(pet, pet.copy(name = "보리"))))
        rejects(valid.copy(pets = listOf(pet.copy(id = " "))))
        rejects(valid.copy(pets = listOf(pet.copy(name = ""))))
        rejects(valid.copy(pets = listOf(pet.copy(name = "가".repeat(21)))))
    }

    @Test fun setupTasksMustBeValidAndBelongToAPet() {
        rejects(valid.copy(tasks = listOf(task, task.copy(title = "밥"))))
        rejects(valid.copy(tasks = listOf(task.copy(title = " "))))
        rejects(valid.copy(tasks = listOf(task.copy(title = "가".repeat(101)))))
        rejects(valid.copy(tasks = listOf(task.copy(note = "가".repeat(1001)))))
        rejects(valid.copy(tasks = listOf(task.copy(time = "25:00"))))
        rejects(valid.copy(tasks = listOf(task.copy(petId = "unknown"))))
        rejects(valid.copy(tasks = (1..101).map { task.copy(id = "t$it") }))
    }
}
