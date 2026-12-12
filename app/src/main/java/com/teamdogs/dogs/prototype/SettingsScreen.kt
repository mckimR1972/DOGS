package com.teamdogs.dogs.prototype

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.BuildConfig
import com.teamdogs.dogs.tips.HealthTipNotice
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme

/** Personal and device settings in one place, opened from the gear icon in the top bar. */
@Composable
fun SettingsScreen(
    demo: Boolean, accountName: String, notificationsEnabled: Boolean,
    onRequestNotifications: () -> Unit, onTestNotification: () -> Unit,
    onEditProfile: (() -> Unit)?, pushSettingsContent: (@Composable () -> Unit)?,
    onExit: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        Box(Modifier.statusBarsPadding()) { BackTopBar(stringResource(R.string.dogs_settings), onBack) }
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
            .widthIn(max = 720.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LanguageSelector()
            SectionHeader(stringResource(R.string.dogs_account))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PersonAvatar(accountName.ifBlank { stringResource(R.string.dogs_me) }, 40.dp)
                Text(if (demo) stringResource(R.string.dogs_demo_mode) else accountName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            }
            onEditProfile?.let { TextLink(stringResource(R.string.dogs_edit_profile), it, Modifier.testTag("edit-profile"), trailing = DogsIcons.ChevronRight) }

            SectionHeader(stringResource(R.string.dogs_notifications))
            Text(if (notificationsEnabled) stringResource(R.string.dogs_notifications_are_on_520) else stringResource(R.string.dogs_notifications_are_off_turn_them_on_for),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(stringResource(R.string.dogs_permissions), onRequestNotifications, height = 44.dp)
                TextLink(stringResource(R.string.dogs_send_test), onTestNotification)
            }
            pushSettingsContent?.invoke()
            Text(stringResource(R.string.dogs_you_can_also_find_updates_in_your),
                style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)

            SectionHeader(stringResource(R.string.dogs_about))
            Text(localized("버전 ${BuildConfig.VERSION_NAME}", "Version ${BuildConfig.VERSION_NAME}"), style = MaterialTheme.typography.bodyMedium)
            Text(localized("오늘의 건강 팁: $HealthTipNotice", "Daily health tips: $HealthTipNotice"), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)

            ListDivider(Modifier.padding(top = 8.dp))
            TextButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp).testTag("sign-out"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Icon(DogsIcons.Logout, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Text(if (demo) stringResource(R.string.dogs_exit_demo) else stringResource(R.string.dogs_sign_out), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
