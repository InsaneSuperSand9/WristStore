package io.github.insanesupersand9.wriststore

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText

/** One app: icon, description, Install / Update / Open / Uninstall, and details. */
@Composable
fun AppDetailScreen(
    state: UiState,
    packageName: String,
    onInstall: (IndexApp) -> Unit,
    onOpen: (String) -> Unit,
    onUninstall: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = state.apps.firstOrNull { it.packageName == packageName }
    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
        ) {
            if (app == null) {
                item {
                    Text(stringResource(R.string.detail_not_found), textAlign = TextAlign.Center)
                }
                return@ScalingLazyColumn
            }

            val installed = state.installed[app.packageName]
            val best = app.bestVersion()
            val update = app.hasUpdate(installed)

            item { AppIcon(app, size = 48.dp) }

            item {
                Text(
                    app.name,
                    style = MaterialTheme.typography.title3,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (app.summary.isNotEmpty()) {
                item {
                    Text(
                        app.summary,
                        style = MaterialTheme.typography.caption2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            // Progress and results of the last action on this app.
            if (state.statusPackage == app.packageName && (state.busy || state.status.isNotEmpty())) {
                item { StatusBlock(state) }
            }

            // Install or update
            if (best == null) {
                item {
                    Text(
                        stringResource(R.string.detail_not_compatible),
                        style = MaterialTheme.typography.caption1,
                        color = MaterialTheme.colors.error,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (installed == null || update) {
                item {
                    Chip(
                        onClick = { onInstall(app) },
                        enabled = !state.busy,
                        label = {
                            Text(
                                stringResource(
                                    if (installed == null) R.string.detail_install else R.string.detail_update,
                                    best.versionName,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = if (best.size > 0) {
                            { Text(Formatter.formatShortFileSize(context, best.size)) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Open and uninstall (not for Wrist Store itself)
            if (installed != null && app.packageName != context.packageName) {
                item {
                    Chip(
                        onClick = { onOpen(app.packageName) },
                        label = { Text(stringResource(R.string.detail_open)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Chip(
                        onClick = { onUninstall(app.packageName) },
                        enabled = !state.busy,
                        label = { Text(stringResource(R.string.detail_uninstall)) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Details
            val shown = best ?: app.versions.firstOrNull()
            if (shown != null) {
                item { InfoLine(stringResource(R.string.detail_version), shown.versionName) }
            }
            if (installed != null) {
                item { InfoLine(stringResource(R.string.detail_installed), installed.versionName) }
            }
            if (shown != null && shown.size > 0) {
                item { InfoLine(stringResource(R.string.detail_size), Formatter.formatShortFileSize(context, shown.size)) }
            }
            val repo = app.repo
            if (repo != null) {
                item { InfoLine(stringResource(R.string.detail_source), repo) }
            }
            val license = app.license
            if (license != null) {
                item { InfoLine(stringResource(R.string.detail_license), license) }
            }
            val antiFeatures = shown?.antiFeatures.orEmpty()
            if (antiFeatures.isNotEmpty()) {
                item { InfoLine(stringResource(R.string.detail_anti_features), antiFeatures.joinToString(", "), warning = true) }
            }
            item {
                Text(
                    app.packageName,
                    style = MaterialTheme.typography.caption3,
                    color = MaterialTheme.colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, warning: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.caption3,
            color = MaterialTheme.colors.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.body2,
            textAlign = TextAlign.Center,
            color = if (warning) MaterialTheme.colors.error else MaterialTheme.colors.onSurface,
        )
    }
}
