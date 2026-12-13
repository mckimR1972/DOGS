package com.teamdogs.dogs

/** Stores both translations so messages retained across activity recreation use the current language. */
data class LocalizedMessage(val korean: String, val english: String) {
    fun text(useEnglish: Boolean = AppLanguage.english): String = if (useEnglish) english else korean
}
