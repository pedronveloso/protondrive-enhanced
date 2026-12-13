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
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.data.workmanager.addTags
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.data.worker.SmartSearchModelWorker
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.TextEmbedderFactory
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Singleton
class SmartSearchModelImpl @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val catalog: EmbeddingModelCatalog,
    private val preferences: SmartSearchPreferences,
    private val store: ModelStore,
    private val engine: EmbeddingEngineHolder,
    private val factory: TextEmbedderFactory,
    private val settings: SearchSettings,
) : SmartSearchModel {

    private val workManager get() = WorkManager.getInstance(appContext)

    /** Bumped for changes that no work reports */
    private val changes = MutableStateFlow(0)

    override val supportedBackends: List<ComputeBackend> get() = catalog.supportedBackends

    override val downloadSizeBytes: Long
        get() = (supportedBackends.firstOrNull { backend -> !preferences.hasFailed(backend) }
            ?: supportedBackends.firstOrNull())
            ?.let { backend -> catalog.file(backend).sizeBytes }
            ?: 0L

    override val state: Flow<SmartSearchModelState> = flow {
        emitAll(
            combine(workManager.getWorkInfosForUniqueWorkFlow(UNIQUE_NAME), changes) { works, _ ->
                state(works.lastOrNull())
            }
        )
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun state(work: WorkInfo?): SmartSearchModelState = when (work?.state) {
        WorkInfo.State.RUNNING -> with(work.progress) {
            if (getBoolean(SmartSearchModelWorker.KEY_CHECKING, false)) {
                SmartSearchModelState.Checking
            } else {
                SmartSearchModelState.Downloading(
                    downloadedBytes = getLong(SmartSearchModelWorker.KEY_BYTES, 0L),
                    totalBytes = getLong(SmartSearchModelWorker.KEY_TOTAL, downloadSizeBytes),
                )
            }
        }
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> SmartSearchModelState.Waiting
        else -> engine.readyBackend()?.let { backend -> SmartSearchModelState.Ready(backend) }
            ?: work?.takeIf { it.state == WorkInfo.State.FAILED }?.let { failed -> failure(failed) }
            ?: SmartSearchModelState.NotInstalled
    }

    private fun failure(work: WorkInfo): SmartSearchModelState.Failed {
        val name = work.outputData.getString(SmartSearchModelWorker.KEY_REASON)
        return SmartSearchModelState.Failed(
            SmartSearchModelState.Reason.entries.firstOrNull { reason -> reason.name == name }
                ?: SmartSearchModelState.Reason.DOWNLOAD
        )
    }

    override suspend fun install(userId: UserId) {
        if (supportedBackends.isEmpty()) return
        preferences.addUser(userId.id)
        // Asked for again after everything failed: give each backend another chance
        if (supportedBackends.all { backend -> preferences.hasFailed(backend) }) preferences.reset()
        if (engine.readyBackend() == null && works().none { work -> work.state == WorkInfo.State.RUNNING }) {
            enqueue(userId)
        }
        changes.update { it + 1 }
    }

    override suspend fun ensureInstalled(userId: UserId) {
        if (supportedBackends.isEmpty()) return
        preferences.addUser(userId.id)
        if (engine.readyBackend() != null) return
        val works = works()
        if (works.any { work -> !work.state.isFinished || work.state == WorkInfo.State.FAILED }) return
        enqueue(userId)
    }

    override suspend fun release(userId: UserId) {
        preferences.removeUser(userId.id)
        if (preferences.users.isNotEmpty()) return
        workManager.cancelUniqueWork(UNIQUE_NAME)
        // Cancelling is asynchronous: wait, so that a run still going does not write after the files are gone
        withTimeoutOrNull(STOP_TIMEOUT) {
            while (works().any { work -> work.state == WorkInfo.State.RUNNING }) delay(STOP_POLL)
        }
        engine.release()
        withContext(Dispatchers.IO) {
            store.deleteAll()
            factory.clearCache()
        }
        preferences.reset()
        changes.update { it + 1 }
    }

    private suspend fun works(): List<WorkInfo> = withContext(Dispatchers.IO) {
        workManager.getWorkInfosForUniqueWork(UNIQUE_NAME).get()
    }

    private suspend fun enqueue(userId: UserId) {
        val wifiOnly = settings.wifiOnly(userId).first()
        workManager.enqueueUniqueWork(
            UNIQUE_NAME,
            // A queued run is replaced for its network constraint to be current: the download resumes
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequest.Builder(SmartSearchModelWorker::class.java)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setInputData(workDataOf(SmartSearchModelWorker.KEY_USER_ID to userId.id))
                .addTags(listOf(userId.id, TAG))
                .build()
        )
    }

    companion object {
        const val UNIQUE_NAME = "smart_search_model"
        const val TAG = "smart_search"
        private const val BACKOFF_SECONDS = 30L
        private val STOP_TIMEOUT = 10.seconds
        private val STOP_POLL = 200.milliseconds
    }
}
