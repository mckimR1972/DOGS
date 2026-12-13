package com.teamdogs.dogs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePromptTest {
    @Test fun freshStartIsAskedToPickALanguage() {
        assertTrue(languagePromptNeeded(hasSelection = false, signedIn = false))
    }

    @Test fun signedInUserFromBeforeTheUpdateIsNotAsked() {
        assertFalse(languagePromptNeeded(hasSelection = false, signedIn = true))
    }

    @Test fun savedChoiceIsNeverAskedAgain() {
        assertFalse(languagePromptNeeded(hasSelection = true, signedIn = false))
        assertFalse(languagePromptNeeded(hasSelection = true, signedIn = true))
    }
}
