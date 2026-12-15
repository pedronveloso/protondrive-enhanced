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

package me.proton.core.drive.search.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import me.proton.core.data.room.db.BaseDao
import me.proton.core.domain.entity.UserId
import kotlinx.coroutines.flow.Flow
import me.proton.core.drive.link.data.api.entity.LinkDto
import me.proton.core.drive.search.data.db.dao.SearchIndexEntryDao.Companion.LINK_FINGERPRINT
import me.proton.core.drive.search.data.db.entity.CrawlCandidate
import me.proton.core.drive.search.data.db.entity.SearchCrawlFolderEntity
import me.proton.core.drive.search.data.db.entity.SearchDiagnosticsCounts
import me.proton.core.drive.search.data.db.entity.StatusCounts

@Dao
abstract class SearchCrawlFolderDao : BaseDao<SearchCrawlFolderEntity>() {

    @Query("SELECT EXISTS(SELECT 1 FROM SearchCrawlFolderEntity WHERE user_id = :userId)")
    abstract suspend fun hasAny(userId: UserId): Boolean


    @Query("SELECT * FROM SearchCrawlFolderEntity WHERE user_id = :userId")
    abstract suspend fun getAll(userId: UserId): List<SearchCrawlFolderEntity>

    /**
     * The next folder to list: one already started first, then any folder never listed. Trashed folders are
     * skipped, and so are folders that failed recently.
     */
    @Query("""
        SELECT l.id AS folder_id, COALESCE(c.next_page, 0) AS next_page, COALESCE(c.attempts, 0) AS attempts,
            COALESCE(c.updated_at, 0) AS updated_at, c.last_successful_update
        FROM LinkEntity l
        LEFT JOIN SearchCrawlFolderEntity c
            ON c.user_id = l.user_id AND c.share_id = l.share_id AND c.folder_id = l.id
        WHERE l.user_id = :userId AND l.share_id = :shareId AND l.type = 1 AND l.trashed_time IS NULL
            AND (c.folder_id IS NULL OR (c.listed_at IS NULL AND c.next_attempt_at <= :now))
        ORDER BY c.folder_id IS NULL, l.id
        LIMIT 1
    """)
    abstract suspend fun getNextFolder(userId: UserId, shareId: String, now: Long): CrawlCandidate?

    /** Folders still to list, including those waiting after a failure. */
    @Query("""
        SELECT COUNT(*) FROM LinkEntity l
        LEFT JOIN SearchCrawlFolderEntity c
            ON c.user_id = l.user_id AND c.share_id = l.share_id AND c.folder_id = l.id
        WHERE l.user_id = :userId AND l.share_id = :shareId AND l.type = 1 AND l.trashed_time IS NULL
            AND (c.folder_id IS NULL OR c.listed_at IS NULL)
    """)
    abstract suspend fun countUnlisted(userId: UserId, shareId: String): Int

    /** One SELECT keeps the diagnostics counts consistent without a separate write transaction. */
    @Query("""
        WITH files AS (
            SELECT COUNT(*) AS files_discovered,
                COUNT(CASE WHEN e.fingerprint = $LINK_FINGERPRINT AND e.name_blob IS NOT NULL
                    THEN 1 END) AS files_indexed_count,
                COUNT(CASE WHEN e.fingerprint = $LINK_FINGERPRINT AND e.name_blob IS NULL
                    AND e.attempts >= :maxAttempts THEN 1 END) AS files_failed
            FROM LinkEntity l
            LEFT JOIN SearchIndexEntryEntity e
                ON e.user_id = l.user_id AND e.share_id = l.share_id AND e.link_id = l.id
            WHERE l.user_id = :userId AND l.share_id = :shareId AND l.parent_id IS NOT NULL
                AND l.type = ${LinkDto.TYPE_FILE}
        ), folders AS (
            SELECT COUNT(CASE WHEN c.listed_at IS NOT NULL THEN 1 END) AS folders_listed,
                COUNT(CASE WHEN c.listed_at IS NULL THEN 1 END) AS folders_pending,
                COUNT(CASE WHEN c.listed_at IS NULL AND c.next_attempt_at > :now THEN 1 END) AS folders_waitingForRetry,
                COUNT(CASE WHEN l.id = :rootId AND c.listed_at IS NOT NULL THEN 1 END) > 0 AS folders_rootListed,
                MAX(c.last_successful_update) AS folders_lastSuccessfulUpdate
            FROM LinkEntity l
            LEFT JOIN SearchCrawlFolderEntity c
                ON c.user_id = l.user_id AND c.share_id = l.share_id AND c.folder_id = l.id
            WHERE l.user_id = :userId AND l.share_id = :shareId AND l.type = 1 AND l.trashed_time IS NULL
        ), vectors AS (
            SELECT CASE WHEN :space IS NOT NULL THEN COUNT(v.link_id) END AS vectors_ready,
                CASE WHEN :space IS NOT NULL THEN COUNT(*) END AS vectors_total
            FROM SearchIndexEntryEntity e
            INNER JOIN LinkEntity l
                ON l.user_id = e.user_id AND l.share_id = e.share_id AND l.id = e.link_id
            LEFT JOIN SearchEmbeddingEntity v
                ON v.user_id = e.user_id AND v.share_id = e.share_id AND v.link_id = e.link_id
                AND v.fingerprint = :space || '|' || e.fingerprint
            WHERE :space IS NOT NULL AND e.user_id = :userId AND e.share_id = :shareId
                AND e.name_blob IS NOT NULL AND e.fingerprint = $LINK_FINGERPRINT
        )
        SELECT files.*, folders.*, vectors.*,
            (SELECT COALESCE(SUM(LENGTH(name_blob)), 0) FROM SearchIndexEntryEntity
                WHERE user_id = :userId AND share_id = :shareId) AS nameBytes,
            (SELECT COALESCE(SUM(LENGTH(vector_blob)), 0) FROM SearchEmbeddingEntity
                WHERE user_id = :userId AND share_id = :shareId) AS vectorBytes,
            (SELECT COUNT(*) FROM SearchDownloadedLinkEntity
                WHERE user_id = :userId AND share_id = :shareId) AS trackedLinks
        FROM files CROSS JOIN folders CROSS JOIN vectors
    """)
    abstract suspend fun getDiagnosticsCounts(
        userId: UserId,
        shareId: String,
        rootId: String,
        now: Long,
        maxAttempts: Int,
        space: String?,
    ): SearchDiagnosticsCounts

    @Query("""
        SELECT
            (SELECT COUNT(*) FROM SearchIndexEntryEntity WHERE user_id = :userId AND name_blob IS NOT NULL)
                AS items_indexed,
            (SELECT COUNT(*) FROM SearchCrawlFolderEntity
                WHERE user_id = :userId AND share_id = :shareId AND listed_at IS NOT NULL) AS folders_listed,
            (SELECT COUNT(*) FROM LinkEntity l
                LEFT JOIN SearchCrawlFolderEntity c
                    ON c.user_id = l.user_id AND c.share_id = l.share_id AND c.folder_id = l.id
                WHERE l.user_id = :userId AND l.share_id = :shareId AND l.type = 1 AND l.trashed_time IS NULL
                    AND (c.folder_id IS NULL OR c.listed_at IS NULL)) AS folders_pending
    """)
    abstract fun observeStatus(userId: UserId, shareId: String): Flow<StatusCounts>

    @Query("DELETE FROM SearchCrawlFolderEntity WHERE user_id = :userId")
    abstract suspend fun deleteAll(userId: UserId)
}
