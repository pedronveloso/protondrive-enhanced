/*
 * Copyright (c) 2026 Proton AG.
 * This file is part of Proton Core.
 *
 * Proton Core is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Proton Core is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Proton Core.  If not, see <https://www.gnu.org/licenses/>.
 */

package me.proton.core.drive.settings.presentation.component

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.proton.core.compose.theme.ProtonDimens
import me.proton.core.compose.theme.ProtonTheme
import me.proton.core.drive.base.presentation.component.ProtonAlertDialog
import me.proton.core.drive.base.presentation.component.ProtonSettingsToggleItem
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.settings.presentation.state.SmartSearchSettingsViewState
import me.proton.core.drive.i18n.R as I18N

@Composable
internal fun SmartSearchSettings(
    viewState: SmartSearchSettingsViewState,
    wifiOnly: Boolean,
    onEnabled: (Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showConfirmation by rememberSaveable { mutableStateOf(false) }
    if (showConfirmation) {
        SmartSearchDialog(
            estimatedDownloadSizeBytes = viewState.estimatedDownloadSizeBytes,
            wifiOnly = wifiOnly,
            onDismiss = { showConfirmation = false },
            onConfirm = {
                showConfirmation = false
                onEnabled(true)
            },
        )
    }
    Column(modifier) {
        ProtonSettingsToggleItem(
            name = stringResource(id = I18N.string.settings_smart_search_title),
            hint = stringResource(id = I18N.string.settings_smart_search_hint),
            value = viewState.enabled,
            // Confirm before enabling a feature that may download a large model.
            onToggle = { enabled -> if (enabled) showConfirmation = true else onEnabled(false) },
        )
        SmartSearchStatus(viewState = viewState, wifiOnly = wifiOnly, onRetry = onRetry)
    }
}

@Composable
private fun SmartSearchStatus(
    viewState: SmartSearchSettingsViewState,
    wifiOnly: Boolean,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val state = viewState.state.takeIf { viewState.enabled }
    val canRetry = state is SmartSearchModelState.Failed || state == SmartSearchModelState.NotInstalled
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canRetry, onClick = onRetry)
            .padding(horizontal = ProtonDimens.DefaultSpacing, vertical = ProtonDimens.ExtraSmallSpacing),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ProtonDimens.SmallSpacing),
        ) {
            val ready = state as? SmartSearchModelState.Ready
            Text(
                text = stringResource(
                    id = if (ready != null) {
                        I18N.string.settings_smart_search_running_on
                    } else {
                        I18N.string.settings_smart_search_supports
                    }
                ),
                color = ProtonTheme.colors.textWeak,
                style = ProtonTheme.typography.body2Regular,
            )
            // NPU, GPU and CPU are written the same in every language
            ComputeBadge(text = (ready?.backend ?: viewState.supported).name)
        }
        val message = when (state) {
            null, is SmartSearchModelState.Ready -> null
            SmartSearchModelState.NotInstalled ->
                stringResource(id = I18N.string.settings_smart_search_not_installed)
            SmartSearchModelState.Waiting -> stringResource(
                id = if (wifiOnly) {
                    I18N.string.settings_smart_search_waiting_wifi
                } else {
                    I18N.string.settings_smart_search_waiting
                }
            )
            is SmartSearchModelState.Downloading -> stringResource(
                I18N.string.settings_smart_search_downloading,
                Formatter.formatShortFileSize(context, state.downloadedBytes),
                Formatter.formatShortFileSize(context, state.totalBytes),
            )
            SmartSearchModelState.Checking -> stringResource(id = I18N.string.settings_smart_search_checking)
            is SmartSearchModelState.Failed -> stringResource(
                id = when (state.reason) {
                    SmartSearchModelState.Reason.STORAGE -> I18N.string.settings_smart_search_failed_storage
                    SmartSearchModelState.Reason.DOWNLOAD -> I18N.string.settings_smart_search_failed_download
                    SmartSearchModelState.Reason.UNSUPPORTED -> I18N.string.settings_smart_search_failed_unsupported
                }
            )
        }
        val progress = viewState.progress.takeIf { state is SmartSearchModelState.Ready }
        progress?.let {
            Text(
                modifier = Modifier.padding(top = ProtonDimens.ExtraSmallSpacing),
                text = stringResource(I18N.string.settings_smart_search_progress, progress.ready, progress.total),
                color = ProtonTheme.colors.textHint,
                style = ProtonTheme.typography.body2Regular,
            )
        }
        message?.let {
            Text(
                modifier = Modifier.padding(top = ProtonDimens.ExtraSmallSpacing),
                text = message,
                color = if (canRetry) ProtonTheme.colors.notificationError else ProtonTheme.colors.textHint,
                style = ProtonTheme.typography.body2Regular,
            )
        }
        if (state is SmartSearchModelState.Downloading && state.totalBytes > 0) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = ProtonDimens.ExtraSmallSpacing),
                progress = { state.downloadedBytes.toFloat() / state.totalBytes },
            )
        }
    }
}

/** Which processor the model uses, or can use. */
@Composable
private fun ComputeBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = ProtonTheme.colors.backgroundSecondary,
        border = BorderStroke(1.dp, ProtonTheme.colors.brandNorm),
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            text = text,
            color = ProtonTheme.colors.brandNorm,
            style = ProtonTheme.typography.captionMedium,
        )
    }
}

@Composable
private fun SmartSearchDialog(
    estimatedDownloadSizeBytes: Long,
    wifiOnly: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val needsDownload = estimatedDownloadSizeBytes > 0
    val message = if (needsDownload) {
        val size = Formatter.formatShortFileSize(LocalContext.current, estimatedDownloadSizeBytes)
        stringResource(I18N.string.settings_smart_search_dialog_message, size)
    } else {
        stringResource(I18N.string.settings_smart_search_dialog_reuse)
    }
    val mobileData = stringResource(id = I18N.string.settings_smart_search_dialog_mobile_data)
    ProtonAlertDialog(
        onDismissRequest = onDismiss,
        titleResId = I18N.string.settings_smart_search_dialog_title,
        text = {
            Text(
                text = if (needsDownload && !wifiOnly) "$message\n\n$mobileData" else message,
                color = ProtonTheme.colors.textNorm,
                style = ProtonTheme.typography.body2Regular,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(
                        id = if (needsDownload) I18N.string.settings_smart_search_dialog_confirm
                        else I18N.string.settings_smart_search_dialog_enable
                    ),
                    color = ProtonTheme.colors.textAccent,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(id = I18N.string.common_cancel_action),
                    color = ProtonTheme.colors.textAccent,
                )
            }
        },
    )
}
