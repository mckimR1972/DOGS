package com.teamdogs.dogs.prototype

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.AppLanguage
import com.teamdogs.dogs.R
import com.teamdogs.dogs.ui.components.SectionHeader

@Composable
internal fun LanguageSelector() {
    val activity = LocalActivity.current ?: return
    SectionHeader(stringResource(R.string.language_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((tag, label) in listOf("ko" to "한국어", "en" to "English")) {
            val english = tag == "en"
            FilterChip(
                modifier = Modifier.testTag("language-$tag"),
                selected = AppLanguage.english == english,
                onClick = {
                    if (AppLanguage.english != english) {
                        AppLanguage.select(activity, english)
                        activity.recreate()
                    }
                },
                label = { Text(label) },
            )
        }
    }
}
