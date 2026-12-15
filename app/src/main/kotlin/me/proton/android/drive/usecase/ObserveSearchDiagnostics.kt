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

package me.proton.android.drive.usecase

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import me.proton.android.drive.db.DriveDatabase
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.base.domain.util.coRunCatchingException
import me.proton.core.drive.search.data.db.entity.SearchDiagnosticsCounts
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.data.manager.SearchIndexingManagerImpl
import me.proton.core.drive.search.data.manager.SmartSearchIndexImpl
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import me.proton.core.drive.share.domain.entity.Share
import me.proton.core.drive.share.domain.extension.creationTimeOrMaxLongIfNull
import me.proton.core.drive.share.domain.repository.ShareRepository
import java.io.File
import javax.inject.Inject

internal data class SearchDiagnostics(
    val searchEnabled: Boolean,
    val wifiOnly: Boolean,
    val smartSearchEnabled: Boolean,
    val crawl: SearchWork,
    val embedding: SearchWork,
    val model: SmartSearchModelState,
    val index: SearchDiagnosticsCounts?,
    val databaseBytes: Long?,
)

internal data class SearchWork(val state: WorkInfo.State?, val retryCount: Int)

class ObserveSearchDiagnostics @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: DriveDatabase,
    private val shares: ShareRepository,
    private val settings: SearchSettings,
    private val smartSearchModel: SmartSearchModel,
    private val modelCatalog: EmbeddingModelCatalog,
) {
    internal operator fun invoke(userId: UserId): Flow<Result<SearchDiagnostics>> = flow {
        while (currentCoroutineContext().isActive) {
            emit(coRunCatchingException { snapshot(userId) })
            delay(REFRESH_INTERVAL_MS)
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun snapshot(userId: UserId): SearchDiagnostics {
        // The share repository reads its local rows. Opening diagnostics must also work offline.
        val mainShare = shares.getSharesFlow(userId, Share.Type.MAIN).toResult().getOrThrow()
            .filter { it.isMain && !it.isLocked }
            .minByOrNull { it.creationTimeOrMaxLongIfNull.value }
        val model = smartSearchModel.state.first()
        val smartSearchEnabled = settings.smartSearchEnabled(userId).first()
        val space = (model as? SmartSearchModelState.Ready)
            ?.takeIf { smartSearchEnabled }
            ?.let { modelCatalog.vectorSpace(it.backend) }
        return SearchDiagnostics(
            searchEnabled = settings.enabled(userId).first(),
            wifiOnly = settings.wifiOnly(userId).first(),
            smartSearchEnabled = smartSearchEnabled,
            crawl = work(SearchIndexingManagerImpl.uniqueName(userId)),
            embedding = work(SmartSearchIndexImpl.uniqueName(userId)),
            model = model,
            index = mainShare?.let { readIndex(it, space) },
            databaseBytes = databaseBytes(),
        )
    }

    private suspend fun readIndex(share: Share, space: String?): SearchDiagnosticsCounts =
        db.searchCrawlFolderDao.getDiagnosticsCounts(
            userId = share.id.userId,
            shareId = share.id.id,
            rootId = share.rootLinkId,
            now = System.currentTimeMillis(),
            maxAttempts = SearchIndexer.MAX_ATTEMPTS,
            space = space,
        )

    private suspend fun work(name: String): SearchWork {
        val works = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name).first()
        for (state in WORK_STATES) {
            val work = works.firstOrNull { it.state == state } ?: continue
            return SearchWork(state, work.runAttemptCount)
        }
        return SearchWork(null, 0)
    }

    private fun databaseBytes(): Long? = db.openHelper.databaseName?.let { name ->
        val file = context.getDatabasePath(name)
        file.length() + File(file.path + "-wal").length()
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 5_000L
        val WORK_STATES = listOf(
            WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.FAILED,
        )
    }
}
