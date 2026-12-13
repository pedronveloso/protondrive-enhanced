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
import me.proton.core.drive.search.data.db.entity.IndexedLink
import me.proton.core.drive.search.data.db.entity.IndexedName
import me.proton.core.drive.search.data.db.entity.PendingLink
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity

@Dao
abstract class SearchIndexEntryDao : BaseDao<SearchIndexEntryEntity>() {

    @Query("SELECT EXISTS(SELECT 1 FROM SearchIndexEntryEntity WHERE user_id = :userId)")
    abstract suspend fun hasAny(userId: UserId): Boolean


    @Query("SELECT * FROM SearchIndexEntryEntity WHERE user_id = :userId")
    abstract suspend fun getAll(userId: UserId): List<SearchIndexEntryEntity>

    /**
     * Links not indexed yet, indexed under an older name, or whose indexing failed less than [maxAttempts]
     * times. The fingerprint is the name hash followed by the tail of the encrypted name, so any rename
     * (even only of case) is noticed without decrypting anything.
     */
    @Query("""
        SELECT l.id AS link_id, l.parent_id AS parent_id, l.name AS name, l.hash AS hash,
            CASE WHEN e.fingerprint = l.hash || '|' || substr(l.name, -$FINGERPRINT_TAIL_LENGTH)
                THEN e.attempts ELSE 0 END AS attempts
        FROM LinkEntity l
        LEFT JOIN SearchIndexEntryEntity e
            ON e.user_id = l.user_id AND e.share_id = l.share_id AND e.link_id = l.id
        WHERE l.user_id = :userId AND l.share_id = :shareId AND l.parent_id IS NOT NULL
            AND (
                e.link_id IS NULL
                OR e.fingerprint != l.hash || '|' || substr(l.name, -$FINGERPRINT_TAIL_LENGTH)
                OR (e.name_blob IS NULL AND e.attempts < :maxAttempts)
            )
        ORDER BY l.parent_id
        LIMIT :limit
    """)
    abstract suspend fun getPending(userId: UserId, shareId: String, maxAttempts: Int, limit: Int): List<PendingLink>

    /** Like [getPending], for the children of one folder only: cheap enough to run after each crawled page. */
    @Query("""
        SELECT l.id AS link_id, l.parent_id AS parent_id, l.name AS name, l.hash AS hash,
            CASE WHEN e.fingerprint = l.hash || '|' || substr(l.name, -$FINGERPRINT_TAIL_LENGTH)
                THEN e.attempts ELSE 0 END AS attempts
        FROM LinkEntity l
        LEFT JOIN SearchIndexEntryEntity e
            ON e.user_id = l.user_id AND e.share_id = l.share_id AND e.link_id = l.id
        WHERE l.user_id = :userId AND l.share_id = :shareId AND l.parent_id = :parentId
            AND (
                e.link_id IS NULL
                OR e.fingerprint != l.hash || '|' || substr(l.name, -$FINGERPRINT_TAIL_LENGTH)
                OR (e.name_blob IS NULL AND e.attempts < :maxAttempts)
            )
        ORDER BY l.id
        LIMIT :limit
    """)
    abstract suspend fun getPendingIn(
        userId: UserId,
        shareId: String,
        parentId: String,
        maxAttempts: Int,
        limit: Int,
    ): List<PendingLink>

    @Query("""
        SELECT l.id AS link_id, l.parent_id AS parent_id, l.type AS type, l.last_modified AS last_modified,
            l.trashed_time AS trashed_time, e.fingerprint AS fingerprint, e.name_blob IS NOT NULL AS has_name
        FROM LinkEntity l
        LEFT JOIN SearchIndexEntryEntity e
            ON e.user_id = l.user_id AND e.share_id = l.share_id AND e.link_id = l.id
        WHERE l.user_id = :userId AND l.share_id = :shareId
    """)
    abstract suspend fun getIndexedLinks(userId: UserId, shareId: String): List<IndexedLink>

    /** The encrypted names of some links. Pass at most a few hundred ids at a time. */
    @Query("""
        SELECT link_id, fingerprint, name_blob FROM SearchIndexEntryEntity
        WHERE user_id = :userId AND share_id = :shareId AND link_id IN (:linkIds) AND name_blob IS NOT NULL
    """)
    abstract suspend fun getNames(userId: UserId, shareId: String, linkIds: List<String>): List<IndexedName>

    @Query("SELECT COUNT(*) FROM SearchIndexEntryEntity WHERE user_id = :userId AND name_blob IS NOT NULL")
    abstract fun getIndexedCount(userId: UserId): kotlinx.coroutines.flow.Flow<Long>

    @Query("DELETE FROM SearchIndexEntryEntity WHERE user_id = :userId")
    abstract suspend fun deleteAll(userId: UserId)

    companion object {
        const val FINGERPRINT_TAIL_LENGTH = 16

        fun fingerprint(hash: String, encryptedName: String) =
            hash + "|" + encryptedName.takeLast(FINGERPRINT_TAIL_LENGTH)
    }
}
