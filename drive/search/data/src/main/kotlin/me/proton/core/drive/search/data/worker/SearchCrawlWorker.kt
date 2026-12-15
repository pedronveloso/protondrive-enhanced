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
import androidx.hilt.work.HiltWorker
import android.app.Notification
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.search.data.crawl.SearchCrawler
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.domain.entity.SearchIndexStatus
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SearchIndexingNotifier
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.notification.domain.entity.NotificationId
import me.proton.core.drive.share.domain.usecase.GetMainShare
import me.proton.core.drive.worker.data.usecase.TransferDataNotifier
import me.proton.core.presentation.app.AppLifecycleProvider
import me.proton.core.util.kotlin.CoreLogger

/**
 * Lists the folders and indexes their names for about eight minutes, then asks for a new run so that no single
 * run holds the device for long. Everything it did is kept: the next run resumes.
 */
@HiltWorker
class SearchCrawlWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val getMainShare: GetMainShare,
    private val crawler: SearchCrawler,
    private val indexer: SearchIndexer,
    private val settings: SearchSettings,
    private val notifier: SearchIndexingNotifier,
    private val manager: SearchIndexingManager,
    private val smartSearchIndex: SmartSearchIndex,
    private val db: SearchDatabase,
    private val transferDataNotifier: TransferDataNotifier,
    private val appLifecycleProvider: AppLifecycleProvider,
) : CoroutineWorker(appContext, workerParams) {

    private val userId = UserId(requireNotNull(inputData.getString(KEY_USER_ID)))

    private val transferDataNotification: kotlin.Result<Pair<NotificationId, Notification>> =
        transferDataNotifier(userId = userId, event = Event.TransferData)

    override suspend fun doWork(): Result {
        if (!settings.enabled(userId).first()) return Result.success()
        // Android only allows a foreground service to start while the app is visible; once started it goes on
        if (appLifecycleProvider.state.value == AppLifecycleProvider.State.Foreground) setForeground()
        val shareId = getMainShare(userId).toResult().getOrElse { error ->
            CoreLogger.w(LogTag.DEFAULT, "Search indexing cannot find the main share: ${error.javaClass.simpleName}")
            // An account that never gets a main share would be retried for ever
            return if (runAttemptCount >= MAX_SHARE_ATTEMPTS) Result.failure() else Result.retry()
        }.id.id
        val start = System.currentTimeMillis()
        var lastNotified = 0L
        val outcome = crawler.crawl(
            userId = userId,
            shareId = shareId,
            canContinue = { System.currentTimeMillis() - start < RUN_DURATION_MS },
            onProgress = { folderId ->
                // Only the folder just listed: looking at every link after each page gets slower with the account
                indexer.indexPendingIn(userId, shareId, folderId)
                val now = System.currentTimeMillis()
                if (now - lastNotified >= NOTIFY_INTERVAL_MS) {
                    lastNotified = now
                    notifier.update(userId, status(shareId))
                }
            },
        )
        indexer.indexPending(userId, shareId)
        smartSearchIndex.update(userId)
        return when (outcome) {
            SearchCrawler.Outcome.FINISHED -> {
                notifier.dismiss(userId)
                Result.success()
            }
            SearchCrawler.Outcome.INTERRUPTED -> {
                manager.start(userId, continuing = true)
                Result.success()
            }
            SearchCrawler.Outcome.RETRY_LATER -> Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo().getOrThrow()

    private fun createForegroundInfo(): kotlin.Result<ForegroundInfo> = coRunCatching {
        val (notificationId, notification) = transferDataNotification.getOrThrow()
        ForegroundInfo(notificationId.id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private suspend fun setForeground() {
        createForegroundInfo()
            .onSuccess { foregroundInfo -> setForeground(foregroundInfo) }
            .onFailure { error ->
                CoreLogger.w(LogTag.NOTIFICATION, "Failed creating foreground info: ${error.javaClass.simpleName}")
            }
    }

    private suspend fun status(shareId: String): SearchIndexStatus =
        db.searchCrawlFolderDao.observeStatus(userId, shareId).first().let { counts ->
            SearchIndexStatus(counts.itemsIndexed, counts.foldersListed, counts.foldersPending)
        }

    companion object {
        const val KEY_USER_ID = "userId"
        const val RUN_DURATION_MS = 8 * 60 * 1000L
        const val NOTIFY_INTERVAL_MS = 2_000L
        const val MAX_SHARE_ATTEMPTS = 5
    }
}
