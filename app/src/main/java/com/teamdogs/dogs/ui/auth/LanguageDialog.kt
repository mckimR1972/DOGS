package com.teamdogs.dogs.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.teamdogs.dogs.ui.components.DogsIcons

/** Both languages stay visible until the first choice, independent of the device locale. */
@Composable
internal fun LanguageDialog(onBack: () -> Unit, onChoose: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.primaryContainer, colors.background))))
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0.06f) }
        Surface(
            modifier = Modifier.padding(20.dp).widthIn(max = 400.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainerLowest,
            shadowElevation = 6.dp,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(DogsIcons.Paw, null, Modifier.size(28.dp), tint = colors.primary)
                    Text("DOGS", style = MaterialTheme.typography.titleLarge, color = colors.primary)
                }
                Spacer(Modifier.height(24.dp))
                Text("언어를 선택해 주세요", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text("Choose your language", style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                listOf("ko" to "한국어", "en" to "English").forEach { (tag, label) ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = { onChoose(tag == "en") },
                        modifier = Modifier.fillMaxWidth().testTag("first-language-$tag"),
                        color = colors.surfaceContainerLowest,
                        border = BorderStroke(1.dp, colors.outlineVariant),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Icon(DogsIcons.ChevronRight, null, Modifier.size(20.dp), tint = colors.primary)
                        }
                    }
                }
            }
        }
    }
}
