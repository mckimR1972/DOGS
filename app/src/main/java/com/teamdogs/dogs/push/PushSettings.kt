package com.teamdogs.dogs.push

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable fun PushSettings() {
    val context=LocalContext.current
    val manager=remember {PushManager.get(context)}
    val state by manager.state.collectAsStateWithLifecycle()
    var timeAlerts by remember { mutableStateOf(manager.timeAlertsEnabled()) }
    PushSettingsContent(state,manager::setEnabled,manager::sync,timeAlerts) { manager.setTimeAlertsEnabled(it); timeAlerts=it }
}

@Composable internal fun PushSettingsContent(state:PushSettingsState,onEnabled:(Boolean)->Unit,onRetry:()->Unit,
    timeAlerts:Boolean?=null,onTimeAlerts:(Boolean)->Unit={}) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.dogs_family_alerts),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            Switch(state.enabled,onEnabled,Modifier.testTag("family-push-toggle"))
        }
        Text(stringResource(R.string.dogs_requests_suggestions_and_schedule_changes),style=MaterialTheme.typography.bodySmall)
        Text(state.message.text(),style=MaterialTheme.typography.bodySmall)
        // Registration retries by itself; the manual retry only shows while it is failing.
        if(state.retry)TextButton(onClick=onRetry) {Text(stringResource(R.string.dogs_check_connection))}
        if(timeAlerts!=null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.dogs_task_reminders),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                Switch(timeAlerts && state.enabled,onTimeAlerts,Modifier.testTag("time-alert-toggle"),enabled=state.enabled)
            }
            Text(if(state.enabled)stringResource(R.string.dogs_get_an_alert_when_a_task_is)
                else stringResource(R.string.dogs_enable_family_alerts_to_get_reminders),style=MaterialTheme.typography.bodySmall)
        }
    }
}
