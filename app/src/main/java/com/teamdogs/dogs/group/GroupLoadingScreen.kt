package com.teamdogs.dogs.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.R
import com.teamdogs.dogs.ui.components.FeatureCard
import com.teamdogs.dogs.ui.components.PrimaryButton
import com.teamdogs.dogs.ui.components.TextLink

@Composable
internal fun GroupLoadingScreen(error: String?, onRetry: () -> Unit, onExit: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(insets),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 600.dp
            Column(
                Modifier.widthIn(max = 1000.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("dogs", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
                    TextLink(stringResource(R.string.dogs_sign_out), onExit)
                }
                if (error == null) {
                    Text(
                        stringResource(R.string.dogs_loading_your_group),
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GroupHomeSkeleton(wide)
                } else {
                    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        PrimaryButton(stringResource(R.string.dogs_retry), onRetry, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHomeSkeleton(wide: Boolean) {
    // Static shapes reserve space without motion or extra TalkBack stops.
    Column(Modifier.fillMaxWidth().testTag("groupLoadingSkeleton"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonShape(Modifier.width(56.dp).height(32.dp))
            SkeletonShape(Modifier.width(84.dp).height(32.dp))
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                SummarySkeleton(Modifier.weight(1f))
                TaskListSkeleton(Modifier.weight(1f))
            }
        } else {
            SummarySkeleton(Modifier.fillMaxWidth())
            TaskListSkeleton(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SummarySkeleton(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonShape(Modifier.width(76.dp).height(12.dp))
        SkeletonShape(Modifier.fillMaxWidth(.72f).height(24.dp))
        SkeletonShape(Modifier.fillMaxWidth(.48f).height(24.dp))
        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
            SkeletonShape(Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.fillMaxWidth(.9f), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(5) { SkeletonShape(Modifier.size(14.dp)) }
            }
        }
        FeatureCard {
            SkeletonShape(Modifier.width(56.dp).height(12.dp))
            Spacer(Modifier.height(10.dp))
            SkeletonShape(Modifier.fillMaxWidth(.62f).height(20.dp))
            Spacer(Modifier.height(10.dp))
            SkeletonShape(Modifier.fillMaxWidth(.4f).height(12.dp))
        }
    }
}

@Composable
private fun TaskListSkeleton(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SkeletonShape(Modifier.width(92.dp).height(18.dp))
        repeat(3) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonShape(Modifier.size(28.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonShape(Modifier.fillMaxWidth(.62f).height(14.dp))
                    SkeletonShape(Modifier.fillMaxWidth(.38f).height(10.dp))
                }
                SkeletonShape(Modifier.width(40.dp).height(12.dp))
            }
        }
    }
}

@Composable
private fun SkeletonShape(modifier: Modifier) {
    Spacer(modifier.background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
}
