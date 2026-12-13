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
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.search.data.embedding.SearchEmbeddingIndexer
import me.proton.core.drive.search.data.manager.SmartSearchIndexImpl
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.share.domain.usecase.GetMainShare
import me.proton.core.drive.worker.data.usecase.TransferDataNotifier
import me.proton.core.presentation.app.AppLifecycleProvider
import me.proton.core.util.kotlin.CoreLogger

/** Gives indexed names their vectors for about eight minutes, then asks for a new run. */
@HiltWorker
class SearchEmbeddingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val getMainShare: GetMainShare,
    private val indexer: SearchEmbeddingIndexer,
    private val settings: SearchSettings,
    private val index: SmartSearchIndexImpl,
    private val transferDataNotifier: TransferDataNotifier,
    private val appLifecycleProvider: AppLifecycleProvider,
) : CoroutineWorker(appContext, workerParams) {

    private val userId = UserId(requireNotNull(inputData.getString(KEY_USER_ID)))

    override suspend fun doWork(): Result {
        if (!settings.enabled(userId).first() || !settings.smartSearchEnabled(userId).first()) return Result.success()
        // Android only allows a foreground service to start while the app is visible; once started it goes on
        if (appLifecycleProvider.state.value == AppLifecycleProvider.State.Foreground) {
            createForegroundInfo()
                .onSuccess { foregroundInfo -> setForeground(foregroundInfo) }
                .onFailure { error ->
                    CoreLogger.w(LogTag.NOTIFICATION, "Failed creating foreground info: ${error.javaClass.simpleName}")
                }
        }
        val shareId = getMainShare(userId).toResult().getOrElse { error ->
            CoreLogger.w(LogTag.DEFAULT, "Smart search cannot find the main share: ${error.javaClass.simpleName}")
            return retry()
        }.id.id
        val start = System.currentTimeMillis()
        val outcome = indexer.embedPending(userId, shareId) {
            !isStopped && System.currentTimeMillis() - start < RUN_DURATION_MS
        }
        return when (outcome) {
            SearchEmbeddingIndexer.Outcome.FINISHED -> Result.success()
            SearchEmbeddingIndexer.Outcome.INTERRUPTED -> {
                index.enqueue(userId, continuing = true)
                Result.success()
            }
            SearchEmbeddingIndexer.Outcome.FAILED -> retry()
        }
    }

    private fun retry() = if (runAttemptCount >= MAX_ATTEMPTS) Result.failure() else Result.retry()

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo().getOrThrow()

    private fun createForegroundInfo(): kotlin.Result<ForegroundInfo> = coRunCatching {
        val (notificationId, notification) =
            transferDataNotifier(userId = userId, event = Event.TransferData).getOrThrow()
        ForegroundInfo(notificationId.id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val KEY_USER_ID = "userId"
        const val RUN_DURATION_MS = 8 * 60 * 1000L
        private const val MAX_ATTEMPTS = 3
    }
}
