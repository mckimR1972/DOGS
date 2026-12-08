package com.teamdogs.dogs.prototype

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
        Box(Modifier.statusBarsPadding()) { BackTopBar("설정", onBack) }
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
            .widthIn(max = 720.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader("계정")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PersonAvatar(accountName.ifBlank { "나" }, 40.dp)
                Text(if (demo) "샘플 체험 중" else accountName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            }
            onEditProfile?.let { TextLink("내 프로필 (사진·이름)", it, Modifier.testTag("edit-profile"), trailing = DogsIcons.ChevronRight) }

            SectionHeader("알림")
            Text(if (notificationsEnabled) "휴대폰 알림이 허용되어 있어요." else "휴대폰 알림이 꺼져 있어요. 허용하면 돌봄 소식을 받을 수 있어요.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("알림 권한 설정", onRequestNotifications, height = 44.dp)
                TextLink("테스트 알림 보내기", onTestNotification)
            }
            pushSettingsContent?.invoke()
            Text("가족 소식은 상단 알림함에서도 확인할 수 있어요.",
                style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)

            SectionHeader("앱 정보")
            Text("버전 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            Text("오늘의 건강 팁: $HealthTipNotice", style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)

            ListDivider(Modifier.padding(top = 8.dp))
            TextButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp).testTag("sign-out"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Icon(DogsIcons.Logout, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                Text(if (demo) "샘플 체험 종료" else "로그아웃", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
