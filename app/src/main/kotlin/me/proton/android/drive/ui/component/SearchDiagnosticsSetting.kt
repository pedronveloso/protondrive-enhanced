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

package me.proton.android.drive.ui.component

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.Flow
import me.proton.android.drive.R
import me.proton.android.drive.usecase.SearchDiagnostics
import me.proton.android.drive.usecase.SearchWork
import me.proton.core.compose.theme.ProtonTheme
import me.proton.core.drive.base.domain.entity.Bytes
import me.proton.core.drive.base.presentation.component.ModalBottomSheet
import me.proton.core.drive.base.presentation.component.ModalBottomSheetViewState
import me.proton.core.drive.base.presentation.component.ProtonSettingsItem
import me.proton.core.drive.base.presentation.component.rememberProtonModalBottomSheetState
import me.proton.core.drive.base.presentation.extension.asHumanReadableString
import me.proton.core.drive.search.data.db.entity.SearchDiagnosticsCounts
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import me.proton.core.drive.i18n.R as I18N

@Composable
internal fun SearchDiagnosticsSetting(
    snapshots: Flow<Result<SearchDiagnostics>>,
    searchAvailable: Boolean,
) {
    val sheetState = rememberProtonModalBottomSheetState()
    ModalBottomSheet(
        sheetState = sheetState,
        viewState = ModalBottomSheetViewState(),
        sheetContent = { runAction ->
            val snapshot by snapshots.collectAsStateWithLifecycle(initialValue = null)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.search_diagnostics_title),
                    style = ProtonTheme.typography.headline,
                )
                val diagnostics = snapshot?.getOrNull()
                when {
                    snapshot == null -> CircularProgressIndicator()
                    diagnostics == null -> Text(stringResource(R.string.search_diagnostics_unavailable))
                    else -> SearchDiagnosticsRows(diagnostics, searchAvailable)
                }
                TextButton(onClick = { runAction {} }) {
                    Text(stringResource(I18N.string.common_close_action))
                }
            }
        },
    ) {
        ProtonSettingsItem(
            name = stringResource(R.string.search_diagnostics_title),
            onClick = sheetState::show,
        )
    }
}

@Composable
private fun SearchDiagnosticsRows(diagnostics: SearchDiagnostics, searchAvailable: Boolean) {
    DiagnosticRow(R.string.search_diagnostics_feature_flag, enabledText(searchAvailable))
    DiagnosticRow(R.string.search_diagnostics_search, enabledText(diagnostics.searchEnabled))
    DiagnosticRow(R.string.search_diagnostics_crawl_worker, diagnostics.crawl.display())
    DiagnosticRow(R.string.search_diagnostics_wifi_only, enabledText(diagnostics.wifiOnly))

    val index = diagnostics.index
    if (index == null) {
        Text(stringResource(R.string.search_diagnostics_share_unavailable))
    } else {
        FileAndFolderRows(index)
    }

    DiagnosticHeading(R.string.search_diagnostics_smart_search)
    DiagnosticRow(R.string.search_diagnostics_smart_setting, enabledText(diagnostics.smartSearchEnabled))
    DiagnosticRow(R.string.search_diagnostics_embedding_worker, diagnostics.embedding.display())
    DiagnosticRow(R.string.search_diagnostics_model, diagnostics.model.display())
    index?.vectors?.let { vectors ->
        DiagnosticRow(R.string.search_diagnostics_vectors_ready, count(vectors.ready))
        DiagnosticRow(R.string.search_diagnostics_vectors_pending, count(vectors.total - vectors.ready))
    }

    DiagnosticHeading(R.string.search_diagnostics_storage)
    if (index != null) {
        DiagnosticRow(R.string.search_diagnostics_index_payload, size(index.nameBytes + index.vectorBytes))
        DiagnosticRow(R.string.search_diagnostics_name_payload, size(index.nameBytes))
        DiagnosticRow(R.string.search_diagnostics_vector_payload, size(index.vectorBytes))
        DiagnosticRow(R.string.search_diagnostics_tracked_links, count(index.trackedLinks))
    }
    diagnostics.databaseBytes?.let { bytes ->
        DiagnosticRow(R.string.search_diagnostics_db_size, size(bytes))
    }
    Text(
        text = stringResource(R.string.search_diagnostics_storage_note),
        style = ProtonTheme.typography.body2Regular,
        color = ProtonTheme.colors.textHint,
    )
}

@Composable
private fun FileAndFolderRows(index: SearchDiagnosticsCounts) {
    val files = index.files
    val folders = index.folders
    DiagnosticHeading(R.string.search_diagnostics_files_and_folders)
    DiagnosticRow(R.string.search_diagnostics_discovered, count(files.discovered))
    DiagnosticRow(
        R.string.search_diagnostics_total,
        if (folders.discoveryComplete) count(files.discovered)
        else stringResource(R.string.search_diagnostics_total_unknown),
    )
    DiagnosticRow(R.string.search_diagnostics_indexed, count(files.indexed))
    DiagnosticRow(R.string.search_diagnostics_pending, count(files.pending))
    DiagnosticRow(R.string.search_diagnostics_failed, count(files.failed))
    DiagnosticRow(R.string.search_diagnostics_folders_listed, count(folders.listed))
    DiagnosticRow(R.string.search_diagnostics_folders_pending, count(folders.pending))
    DiagnosticRow(R.string.search_diagnostics_folders_retry, count(folders.waitingForRetry))
    folders.lastSuccessfulUpdate?.let { timestamp ->
        DiagnosticRow(
            R.string.search_diagnostics_last_crawl,
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(timestamp)),
        )
    }
    Text(
        text = stringResource(R.string.search_diagnostics_counts_note),
        style = ProtonTheme.typography.body2Regular,
        color = ProtonTheme.colors.textHint,
    )
}

@Composable
private fun DiagnosticHeading(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        modifier = Modifier.padding(top = 8.dp),
        style = ProtonTheme.typography.body1Medium,
    )
}

@Composable
private fun DiagnosticRow(@StringRes label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(label),
            modifier = Modifier.weight(1f),
            style = ProtonTheme.typography.body2Regular,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = ProtonTheme.typography.body2Medium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun SearchWork.display(): String {
    val label = stringResource(
        when (state) {
            WorkInfo.State.RUNNING -> R.string.search_diagnostics_running
            WorkInfo.State.ENQUEUED -> R.string.search_diagnostics_queued
            WorkInfo.State.BLOCKED -> R.string.search_diagnostics_blocked
            WorkInfo.State.FAILED -> R.string.search_diagnostics_worker_failed
            else -> R.string.search_diagnostics_idle
        }
    )
    return if (retryCount > 0) stringResource(R.string.search_diagnostics_worker_retries, label, retryCount) else label
}

@Composable
private fun SmartSearchModelState.display(): String = when (this) {
    SmartSearchModelState.NotInstalled -> stringResource(R.string.search_diagnostics_model_missing)
    SmartSearchModelState.Waiting -> stringResource(R.string.search_diagnostics_queued)
    SmartSearchModelState.Checking -> stringResource(R.string.search_diagnostics_model_checking)
    is SmartSearchModelState.Downloading -> stringResource(
        R.string.search_diagnostics_model_downloading, size(downloadedBytes), size(totalBytes),
    )
    is SmartSearchModelState.Ready -> stringResource(R.string.search_diagnostics_model_ready, backend.name)
    is SmartSearchModelState.Failed -> stringResource(
        when (reason) {
            SmartSearchModelState.Reason.STORAGE -> R.string.search_diagnostics_model_storage_error
            SmartSearchModelState.Reason.DOWNLOAD -> R.string.search_diagnostics_model_download_error
            SmartSearchModelState.Reason.UNSUPPORTED -> R.string.search_diagnostics_model_unsupported
        }
    )
}

@Composable
private fun enabledText(enabled: Boolean): String =
    stringResource(if (enabled) R.string.search_diagnostics_on else R.string.search_diagnostics_off)

@Composable
private fun size(bytes: Long): String = Bytes(bytes).asHumanReadableString(LocalContext.current)

private fun count(value: Long): String = NumberFormat.getIntegerInstance().format(value)
