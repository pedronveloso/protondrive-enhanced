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

package me.proton.core.drive.search.data.manager

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.transform
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.data.workmanager.addTags
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.worker.SearchCrawlWorker
import me.proton.core.drive.search.domain.entity.SearchIndexStatus
import me.proton.core.drive.search.domain.repository.SearchDataRepository
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SearchIndexingNotifier
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.share.domain.usecase.GetMainShare
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class SearchIndexingManagerImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val settings: SearchSettings,
    private val searchDataRepository: SearchDataRepository,
    private val notifier: SearchIndexingNotifier,
    private val getMainShare: GetMainShare,
    private val db: SearchDatabase,
) : SearchIndexingManager {

    private val workManager get() = WorkManager.getInstance(appContext)

    /** A continuation is queued behind the run that asks for it, so the two never run at once. */
    override suspend fun start(userId: UserId, continuing: Boolean) {
        val wifiOnly = settings.wifiOnly(userId).first()
        workManager.enqueueUniqueWork(
            uniqueName(userId),
            if (continuing) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequest.Builder(SearchCrawlWorker::class.java)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .setInputData(Data.Builder().putString(SearchCrawlWorker.KEY_USER_ID, userId.id).build())
                .addTags(listOf(userId.id, TAG))
                .build()
        )
    }

    override suspend fun stop(userId: UserId) {
        workManager.cancelUniqueWork(uniqueName(userId))
        notifier.dismiss(userId)
    }

    override suspend fun disable(userId: UserId) {
        stop(userId)
        awaitStopped(userId)
        if (searchDataRepository.hasSearchData(userId)) searchDataRepository.removeSearchData(userId)
    }

    /**
     * Cancelling work is asynchronous: a run still going could write after the index is removed, so wait for it
     * to end (a few seconds at most) before removing anything.
     */
    private suspend fun awaitStopped(userId: UserId) {
        withTimeoutOrNull(STOP_TIMEOUT) {
            while (isRunning(userId)) delay(STOP_POLL)
        }
    }

    private suspend fun isRunning(userId: UserId): Boolean = withContext(Dispatchers.IO) {
        workManager.getWorkInfosForUniqueWork(uniqueName(userId)).get()
            .any { info -> info.state == WorkInfo.State.RUNNING }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun status(userId: UserId): Flow<SearchIndexStatus> = flow {
        emit(getMainShare(userId).toResult().getOrNull()?.id?.id)
    }.flatMapLatest { shareId ->
        shareId?.let {
            db.searchCrawlFolderDao.observeStatus(userId, shareId)
                .map { counts -> SearchIndexStatus(counts.itemsIndexed, counts.foldersListed, counts.foldersPending) }
                // The counts change with every crawled page: pass the first at once, then at most one a second
                .conflate()
                .transform { status ->
                    emit(status)
                    delay(STATUS_INTERVAL)
                }
        } ?: emptyFlow()
    }

    companion object {
        const val TAG = "search_indexing"
        private const val BACKOFF_MINUTES = 1L
        private val STATUS_INTERVAL = 1.seconds
        private val STOP_TIMEOUT = 10.seconds
        private val STOP_POLL = 200.milliseconds

        fun uniqueName(userId: UserId) = "search_indexing_${userId.id}"
    }
}
