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

package me.proton.core.drive.search.data.worker

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.search.data.download.ModelInstaller
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.worker.data.usecase.TransferDataNotifier
import me.proton.core.presentation.app.AppLifecycleProvider
import me.proton.core.util.kotlin.CoreLogger

/** Downloads the smart search model and checks that it works here. A new run resumes the download. */
@HiltWorker
class SmartSearchModelWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val installer: ModelInstaller,
    private val index: SmartSearchIndex,
    private val transferDataNotifier: TransferDataNotifier,
    private val appLifecycleProvider: AppLifecycleProvider,
) : CoroutineWorker(appContext, workerParams) {

    private val userId = UserId(requireNotNull(inputData.getString(KEY_USER_ID)))

    override suspend fun doWork(): Result {
        // Android only allows a foreground service to start while the app is visible; once started it goes on
        if (appLifecycleProvider.state.value == AppLifecycleProvider.State.Foreground) {
            createForegroundInfo()
                .onSuccess { foregroundInfo -> setForeground(foregroundInfo) }
                .onFailure { error ->
                    CoreLogger.w(LogTag.NOTIFICATION, "Failed creating foreground info: ${error.javaClass.simpleName}")
                }
        }
        val result = installer.install { state ->
            when (state) {
                is SmartSearchModelState.Downloading -> setProgress(
                    workDataOf(KEY_BYTES to state.downloadedBytes, KEY_TOTAL to state.totalBytes)
                )
                SmartSearchModelState.Checking -> setProgress(workDataOf(KEY_CHECKING to true))
                else -> Unit
            }
        }
        return when (result) {
            is ModelInstaller.Result.Ready -> {
                index.update(userId)
                Result.success()
            }
            is ModelInstaller.Result.Failed ->
                if (result.retryable && runAttemptCount < MAX_ATTEMPTS) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(KEY_REASON to result.reason.name))
                }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo().getOrThrow()

    private fun createForegroundInfo(): kotlin.Result<ForegroundInfo> = coRunCatching {
        val (notificationId, notification) =
            transferDataNotifier(userId = userId, event = Event.TransferData).getOrThrow()
        ForegroundInfo(notificationId.id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val KEY_USER_ID = "userId"
        const val KEY_BYTES = "bytes"
        const val KEY_TOTAL = "total"
        const val KEY_CHECKING = "checking"
        const val KEY_REASON = "reason"
        private const val MAX_ATTEMPTS = 8
    }
}
