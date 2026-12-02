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
    PushSettingsContent(state,manager::setEnabled,manager::sync)
}

@Composable internal fun PushSettingsContent(state:PushSettingsState,onEnabled:(Boolean)->Unit,onRetry:()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text("가족 소식 푸시",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            Switch(state.enabled,onEnabled,Modifier.testTag("family-push-toggle"))
        }
        Text("이 기기의 요청·제안·일정 변경 알림",style=MaterialTheme.typography.bodySmall)
        Text(state.message,style=MaterialTheme.typography.bodySmall)
        TextButton(onClick=onRetry) {Text("푸시 연결 다시 확인")}
        Text("ToDo 시간 알림은 다음 단계에서 연결돼요.",style=MaterialTheme.typography.bodySmall)
    }
}
