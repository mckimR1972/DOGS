package com.teamdogs.dogs.push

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
            Text("가족 소식 푸시",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            Switch(state.enabled,onEnabled,Modifier.testTag("family-push-toggle"))
        }
        Text("이 기기의 요청·제안·일정 변경 알림",style=MaterialTheme.typography.bodySmall)
        Text(state.message,style=MaterialTheme.typography.bodySmall)
        // Registration retries by itself; the manual retry only shows while it is failing.
        if(state.retry)TextButton(onClick=onRetry) {Text("푸시 연결 다시 확인")}
        if(timeAlerts!=null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text("돌봄 시간 알림",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                Switch(timeAlerts && state.enabled,onTimeAlerts,Modifier.testTag("time-alert-toggle"),enabled=state.enabled)
            }
            Text(if(state.enabled)"ToDo 예정 시간이 되면 이 기기에 알려 드려요. 끄면 알림함에만 남아요."
                else "가족 소식 푸시를 켜야 시간 알림도 받을 수 있어요.",style=MaterialTheme.typography.bodySmall)
        }
    }
}
