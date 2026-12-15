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

package me.proton.core.drive.search.data.crawl

import android.database.sqlite.SQLiteConstraintException
import android.os.SystemClock
import kotlinx.coroutines.delay
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.provider.ConfigurationProvider
import me.proton.core.drive.folder.domain.repository.FolderRepository
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.link.domain.extension.isNotExists
import me.proton.core.drive.link.domain.handler.LinkNotFoundHandler
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.entity.CrawlCandidate
import me.proton.core.drive.search.data.db.entity.SearchCrawlFolderEntity
import me.proton.core.drive.search.domain.repository.SearchDataRepository
import me.proton.core.drive.share.domain.entity.ShareId
import javax.inject.Inject
import kotlin.math.min

/**
 * Lists every folder of a share, page by page, so the indexer finds all the names. What it stores is tracked
 * so it can be removed again, and the progress is kept in the database: a stopped crawl resumes where it was.
 * Folders are not marked as fetched before their last page, so a half-listed folder never looks complete.
 */
class SearchCrawler @Inject constructor(
    private val db: SearchDatabase,
    private val folderRepository: FolderRepository,
    private val searchDataRepository: SearchDataRepository,
    private val linkNotFoundHandler: LinkNotFoundHandler,
    private val configurationProvider: ConfigurationProvider,
) {
    enum class Outcome {
        /** Every folder is listed. */
        FINISHED,

        /** Told to stop; resume later. */
        INTERRUPTED,

        /** Folders are left but failing or waiting after a failure; try again later. */
        RETRY_LATER,
    }

    private enum class FolderResult { LISTED, PARTIAL, FAILED, GONE }

    /**
     * @param onProgress called after each stored page, with the IDs of the links on that page
     * @param canContinue checked between pages
     * @param pageDelayMs minimum interval between the start of successive requests for the same folder
     */
    suspend fun crawl(
        userId: UserId,
        shareId: String,
        now: () -> Long = System::currentTimeMillis,
        pageDelayMs: Long = PAGE_DELAY_MS,
        elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
        canContinue: () -> Boolean = { true },
        onProgress: suspend (linkIds: List<LinkId>) -> Unit = {},
    ): Outcome {
        var failures = 0
        while (true) {
            if (!canContinue()) return Outcome.INTERRUPTED
            val folder = db.searchCrawlFolderDao.getNextFolder(userId, shareId, now())
                ?: return if (db.searchCrawlFolderDao.countUnlisted(userId, shareId) == 0) {
                    Outcome.FINISHED
                } else {
                    Outcome.RETRY_LATER
                }
            when (crawlFolder(userId, shareId, folder, now, pageDelayMs, elapsedRealtime, canContinue, onProgress)) {
                FolderResult.FAILED -> if (++failures >= MAX_CONSECUTIVE_FAILURES) return Outcome.RETRY_LATER
                FolderResult.PARTIAL -> return Outcome.INTERRUPTED
                FolderResult.LISTED, FolderResult.GONE -> failures = 0
            }
        }
    }

    @Suppress("LongParameterList")
    private suspend fun crawlFolder(
        userId: UserId,
        shareId: String,
        candidate: CrawlCandidate,
        now: () -> Long,
        pageDelayMs: Long,
        elapsedRealtime: () -> Long,
        canContinue: () -> Boolean,
        onProgress: suspend (linkIds: List<LinkId>) -> Unit,
    ): FolderResult {
        val folderId = FolderId(ShareId(userId, shareId), candidate.folderId)
        val pageSize = configurationProvider.uiPageSize
        // A cursor left a long time ago may no longer match the server's order
        var page = if (now() - candidate.updatedAt > STALE_CURSOR_MS) 0 else candidate.nextPage
        var lastSuccessfulUpdate = candidate.lastSuccessfulUpdate
        while (true) {
            val requestStart = elapsedRealtime()
            val (links, saveAction) = folderRepository
                .fetchFolderChildren(folderId, page, pageSize, markAsFetched = false)
                .getOrElse { error ->
                    if (error.isNotExists) {
                        linkNotFoundHandler.onLinkNotFound(folderId)
                        return FolderResult.GONE
                    }
                    saveFailure(userId, shareId, candidate, page, now(), lastSuccessfulUpdate)
                    return FolderResult.FAILED
                }
            val last = links.size < pageSize
            val linkIds = links.map { link -> link.id }
            searchDataRepository.saveAndTrack(userId, linkIds) {
                saveAction()
                if (last) folderRepository.markFolderChildrenAsFetched(folderId)
            }
            val savedAt = now()
            val recorded = record(
                SearchCrawlFolderEntity(
                    userId = userId,
                    shareId = shareId,
                    folderId = candidate.folderId,
                    nextPage = if (last) page else page + 1,
                    listedAt = if (last) savedAt else null,
                    attempts = 0,
                    nextAttemptAt = 0,
                    updatedAt = savedAt,
                    lastSuccessfulUpdate = savedAt,
                )
            )
            // The folder was deleted while it was being listed
            if (!recorded) return FolderResult.GONE
            lastSuccessfulUpdate = savedAt
            onProgress(linkIds)
            if (last) return FolderResult.LISTED
            page++
            if (!canContinue()) return FolderResult.PARTIAL
            delay(pageDelayMs - (elapsedRealtime() - requestStart))
            if (!canContinue()) return FolderResult.PARTIAL
        }
    }

    private suspend fun saveFailure(
        userId: UserId,
        shareId: String,
        candidate: CrawlCandidate,
        page: Int,
        now: Long,
        lastSuccessfulUpdate: Long?,
    ) {
        val attempts = candidate.attempts + 1
        record(
            SearchCrawlFolderEntity(
                userId = userId,
                shareId = shareId,
                folderId = candidate.folderId,
                nextPage = page,
                listedAt = null,
                attempts = attempts,
                nextAttemptAt = now + backoff(attempts),
                updatedAt = now,
                lastSuccessfulUpdate = lastSuccessfulUpdate,
            )
        )
    }

    /** False when the folder no longer exists: its row cannot be written then. */
    private suspend fun record(entity: SearchCrawlFolderEntity): Boolean = try {
        db.searchCrawlFolderDao.insertOrUpdate(entity)
        true
    } catch (_: SQLiteConstraintException) {
        false
    }

    companion object {
        const val PAGE_DELAY_MS = 250L
        const val MAX_CONSECUTIVE_FAILURES = 3
        const val STALE_CURSOR_MS = 10 * 60 * 1000L
        private const val BASE_BACKOFF_MS = 30_000L
        private const val MAX_BACKOFF_MS = 60 * 60 * 1000L

        internal fun backoff(attempts: Int): Long =
            min(MAX_BACKOFF_MS, BASE_BACKOFF_MS shl min(attempts - 1, MAX_BACKOFF_SHIFT))

        private const val MAX_BACKOFF_SHIFT = 7
    }
}
