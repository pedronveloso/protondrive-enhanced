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
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.data.workmanager.addTags
import me.proton.core.drive.base.domain.extension.filterSuccessOrError
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.worker.SearchEmbeddingWorker
import me.proton.core.drive.search.domain.entity.SmartSearchProgress
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import me.proton.core.drive.share.domain.usecase.GetMainShare
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Singleton
class SmartSearchIndexImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val db: SearchDatabase,
    private val settings: SearchSettings,
    private val engine: EmbeddingEngineHolder,
    private val catalog: EmbeddingModelCatalog,
    private val model: SmartSearchModel,
    private val getMainShare: GetMainShare,
) : SmartSearchIndex {

    private val workManager get() = WorkManager.getInstance(appContext)

    override suspend fun update(userId: UserId) {
        if (!settings.enabled(userId).first() || !settings.smartSearchEnabled(userId).first()) return
        if (engine.readyBackend() == null) return
        // A run goes round until nothing is left, so one that is going covers this request too
        enqueue(userId, continuing = false)
    }

    /** A continuation is queued behind the run that asks for it, so the two never run at once. */
    fun enqueue(userId: UserId, continuing: Boolean) {
        workManager.enqueueUniqueWork(
            uniqueName(userId),
            if (continuing) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequest.Builder(SearchEmbeddingWorker::class.java)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .setInputData(workDataOf(SearchEmbeddingWorker.KEY_USER_ID to userId.id))
                .addTags(listOf(userId.id, SmartSearchModelImpl.TAG))
                .build()
        )
    }

    override suspend fun stop(userId: UserId) {
        workManager.cancelUniqueWork(uniqueName(userId))
    }

    override suspend fun remove(userId: UserId) {
        stop(userId)
        // Cancelling is asynchronous: a run still going could write after the vectors are removed
        withTimeoutOrNull(STOP_TIMEOUT) {
            while (isRunning(userId)) delay(STOP_POLL)
        }
        db.searchEmbeddingDao.deleteAll(userId)
    }

    private suspend fun isRunning(userId: UserId): Boolean = withContext(Dispatchers.IO) {
        workManager.getWorkInfosForUniqueWork(uniqueName(userId)).get()
            .any { info -> info.state == WorkInfo.State.RUNNING }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun progress(userId: UserId): Flow<SmartSearchProgress> = model.state
        .map { engine.readyBackend() }
        .distinctUntilChanged()
        .flatMapLatest { backend ->
            if (backend == null) return@flatMapLatest flowOf(SmartSearchProgress(0, 0))
            getMainShare(userId)
                .filterSuccessOrError()
                .map { result -> result.toResult().getOrNull()?.id?.id }
                .distinctUntilChanged()
                .flatMapLatest { shareId ->
                    if (shareId == null) {
                        flowOf(SmartSearchProgress(0, 0))
                    } else {
                        db.searchEmbeddingDao.observeCounts(userId, shareId, catalog.vectorSpace(backend))
                            .map { counts -> SmartSearchProgress(counts.ready, counts.total) }
                    }
                }
        }
        .onStart { emit(SmartSearchProgress(0, 0)) }
        .distinctUntilChanged()

    companion object {
        private val STOP_TIMEOUT = 10.seconds
        private val STOP_POLL = 200.milliseconds

        fun uniqueName(userId: UserId) = "search_embedding_${userId.id}"
    }
}
