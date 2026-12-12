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
import androidx.work.CoroutineWorker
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
import me.proton.core.drive.share.domain.usecase.GetMainShare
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
    private val db: SearchDatabase,
) : CoroutineWorker(appContext, workerParams) {

    private val userId = UserId(requireNotNull(inputData.getString(KEY_USER_ID)))

    override suspend fun doWork(): Result {
        if (!settings.enabled(userId).first()) return Result.success()
        val shareId = getMainShare(userId).toResult().getOrElse { error ->
            CoreLogger.w(LogTag.DEFAULT, "Search indexing cannot find the main share: ${error.javaClass.simpleName}")
            return Result.retry()
        }.id.id
        val start = System.currentTimeMillis()
        var lastNotified = 0L
        val outcome = crawler.crawl(
            userId = userId,
            shareId = shareId,
            canContinue = { System.currentTimeMillis() - start < RUN_DURATION_MS },
            onProgress = {
                indexer.indexPending(userId, shareId)
                val now = System.currentTimeMillis()
                if (now - lastNotified >= NOTIFY_INTERVAL_MS) {
                    lastNotified = now
                    notifier.update(userId, status(shareId))
                }
            },
        )
        indexer.indexPending(userId, shareId)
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

    private suspend fun status(shareId: String): SearchIndexStatus =
        db.searchCrawlFolderDao.observeStatus(userId, shareId).first().let { counts ->
            SearchIndexStatus(counts.filesIndexed, counts.foldersListed, counts.foldersPending)
        }

    companion object {
        const val KEY_USER_ID = "userId"
        const val RUN_DURATION_MS = 8 * 60 * 1000L
        const val NOTIFY_INTERVAL_MS = 2_000L
    }
}
