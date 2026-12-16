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
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController

/** Things only the Activity can do (they start other apps' screens). */
class AppActions(
    val openInstallSettings: () -> Unit,
    val openApp: (packageName: String) -> Unit,
    val uninstall: (packageName: String) -> Unit,
)

private const val ROUTE_LIST = "list"
private const val ROUTE_APP = "app/{pkg}"

@Composable
fun WearApp(vm: MainViewModel, actions: AppActions) {
    val state by vm.state.collectAsState()

    // Keep the screen on while downloading, otherwise Wear OS may cut the network.
    val view = LocalView.current
    DisposableEffect(state.busy) {
        view.keepScreenOn = state.busy
        onDispose { view.keepScreenOn = false }
    }

    MaterialTheme {
        // Swipe right goes back from the detail screen to the list.
        val nav = rememberSwipeDismissableNavController()
        SwipeDismissableNavHost(navController = nav, startDestination = ROUTE_LIST) {
            composable(ROUTE_LIST) {
                AppListScreen(
                    state = state,
                    onOpenInstallSettings = actions.openInstallSettings,
                    onRefresh = vm::refreshIndex,
                    onUpdateAll = vm::updateAll,
                    onSelect = { app -> nav.navigate("app/${app.packageName}") },
                )
            }
            composable(ROUTE_APP) { entry ->
                AppDetailScreen(
                    state = state,
                    packageName = entry.arguments?.getString("pkg").orEmpty(),
                    onInstall = { vm.install(it) },
                    onOpen = actions.openApp,
                    onUninstall = actions.uninstall,
                )
            }
        }
    }
}

@Composable
private fun AppListScreen(
    state: UiState,
    onOpenInstallSettings: () -> Unit,
    onRefresh: () -> Unit,
    onUpdateAll: () -> Unit,
    onSelect: (IndexApp) -> Unit,
) {
    // Wrist Store itself is not listed with the other apps; it only shows up when it has an update.
    val self = state.apps.firstOrNull { it.packageName == Config.SELF_PACKAGE }
    val selfInstalled = self?.let { state.installed[it.packageName] }
    val selfUpdate: IndexApp? = self?.takeIf { BuildConfig.SELF_UPDATE && it.hasUpdate(selfInstalled) }

    // Apps with an update first, the rest keeps the index order (by name).
    val apps = state.apps
        .filter { it.packageName != Config.SELF_PACKAGE }
        .sortedByDescending { it.hasUpdate(state.installed[it.packageName]) }
    val updateCount = apps.count { it.hasUpdate(state.installed[it.packageName]) }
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

            if (selfUpdate != null) {
                item {
                    Chip(
                        onClick = { onSelect(selfUpdate) },
                        icon = { AppIcon(selfUpdate) },
                        label = { Text(stringResource(R.string.self_update_available)) },
                        secondaryLabel = {
                            Text(
                                stringResource(
                                    R.string.version_update,
                                    selfInstalled?.versionName.orEmpty(),
                                    selfUpdate.bestVersion()?.versionName.orEmpty(),
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (updateCount > 0) {
                item {
                    Chip(
                        onClick = onUpdateAll,
                        enabled = !state.busy,
                        label = { Text(stringResource(R.string.update_all, updateCount)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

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
                    onClick = { onSelect(app) },
                )
            }

            item {
                Chip(
                    onClick = onRefresh,
                    enabled = !state.loadingIndex,
                    label = { Text(stringResource(if (state.loadingIndex) R.string.refreshing else R.string.refresh_list)) },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                Text(
                    stringResource(R.string.footer_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.caption3,
                    color = MaterialTheme.colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AppChip(app: IndexApp, installed: Installed?, onClick: () -> Unit) {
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
        icon = { AppIcon(app) },
        label = { Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = { Text(secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Installed and up to date = muted, everything actionable = primary colour.
        colors = if (installed != null && !update) ChipDefaults.secondaryChipColors() else ChipDefaults.primaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun StatusBlock(state: UiState) {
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
