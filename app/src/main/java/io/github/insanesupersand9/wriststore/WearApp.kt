package io.github.insanesupersand9.wriststore

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText

@Composable
fun WearApp(vm: MainViewModel, onOpenInstallSettings: () -> Unit) {
    val state by vm.state.collectAsState()

    // Keep the screen on while downloading, otherwise Wear OS may cut the network.
    val view = LocalView.current
    DisposableEffect(state.busy) {
        view.keepScreenOn = state.busy
        onDispose { view.keepScreenOn = false }
    }

    // Apps with an update first, the rest keeps the index order (by name).
    val apps = state.apps.sortedByDescending { it.hasUpdate(state.installed[it.packageName]) }

    MaterialTheme {
        val listState = rememberScalingLazyListState()
        Scaffold(
            timeText = { TimeText() },
            positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
        ) {
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
            ) {
                item { ListHeader { Text(stringResource(R.string.app_name)) } }

                item { StatusBlock(state) }

                if (!state.canInstall) {
                    item {
                        Chip(
                            onClick = onOpenInstallSettings,
                            label = { Text(stringResource(R.string.allow_install)) },
                            secondaryLabel = { Text(stringResource(R.string.allow_install_hint)) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                items(apps, key = { it.packageName }) { app ->
                    AppChip(
                        app = app,
                        installed = state.installed[app.packageName],
                        enabled = !state.busy,
                        onClick = { vm.install(app) },
                    )
                }

                item {
                    Chip(
                        onClick = { vm.refreshIndex() },
                        enabled = !state.loadingIndex,
                        label = { Text(stringResource(if (state.loadingIndex) R.string.refreshing else R.string.refresh_list)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppChip(app: IndexApp, installed: Installed?, enabled: Boolean, onClick: () -> Unit) {
    val best = app.bestVersion()
    val update = app.hasUpdate(installed)
    val secondary = when {
        best == null -> stringResource(R.string.not_for_this_watch)
        installed == null -> best.versionName
        update -> stringResource(R.string.version_update, installed.versionName, best.versionName)
        else -> stringResource(R.string.version_installed, installed.versionName)
    }
    Chip(
        onClick = onClick,
        enabled = enabled && best != null,
        icon = { AppIcon(app) },
        label = { Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = { Text(secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Installed and up to date = muted, everything actionable = primary colour.
        colors = if (installed != null && !update) ChipDefaults.secondaryChipColors() else ChipDefaults.primaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StatusBlock(state: UiState) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        if (state.busy) {
            val p = state.progress
            if (p != null) {
                CircularProgressIndicator(progress = p, modifier = Modifier.size(32.dp))
                Text("${(p * 100).toInt()}%", style = MaterialTheme.typography.caption2)
            } else {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
        if (state.status.isNotEmpty()) {
            Text(
                state.status,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption1,
            )
        }
    }
}
