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
import kotlinx.coroutines.flow.Flow
import me.proton.core.data.room.db.BaseDao
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.data.db.entity.EmbeddingCounts
import me.proton.core.drive.search.data.db.entity.IndexedName
import me.proton.core.drive.search.data.db.entity.SearchEmbeddingEntity
import me.proton.core.drive.search.data.db.entity.StoredVector

@Dao
abstract class SearchEmbeddingDao : BaseDao<SearchEmbeddingEntity>() {

    @Query("SELECT EXISTS(SELECT 1 FROM SearchEmbeddingEntity WHERE user_id = :userId)")
    abstract suspend fun hasAny(userId: UserId): Boolean

    /**
     * Indexed names with no vector of [space], or one made from an older name. Pages by link id, so that a
     * name the model fails on does not come back within the same pass. Start with an empty [after].
     */
    @Query("""
        SELECT e.link_id AS link_id, e.fingerprint AS fingerprint, e.name_blob AS name_blob
        FROM SearchIndexEntryEntity e
        LEFT JOIN SearchEmbeddingEntity v
            ON v.user_id = e.user_id AND v.share_id = e.share_id AND v.link_id = e.link_id
        WHERE e.user_id = :userId AND e.share_id = :shareId AND e.name_blob IS NOT NULL
            AND e.link_id > :after
            AND (v.link_id IS NULL OR v.fingerprint != :space || '|' || e.fingerprint)
        ORDER BY e.link_id
        LIMIT :limit
    """)
    abstract suspend fun getPending(
        userId: UserId,
        shareId: String,
        space: String,
        after: String,
        limit: Int,
    ): List<IndexedName>

    @Query("""
        SELECT v.link_id AS link_id, v.fingerprint AS fingerprint, v.vector_blob AS vector_blob
        FROM SearchEmbeddingEntity v
        INNER JOIN SearchIndexEntryEntity e
            ON e.user_id = v.user_id AND e.share_id = v.share_id AND e.link_id = v.link_id
        WHERE v.user_id = :userId AND v.share_id = :shareId AND v.fingerprint = :space || '|' || e.fingerprint
    """)
    abstract suspend fun getVectors(userId: UserId, shareId: String, space: String): List<StoredVector>

    @Query("""
        SELECT COUNT(v.link_id) AS ready, COUNT(*) AS total
        FROM SearchIndexEntryEntity e
        LEFT JOIN SearchEmbeddingEntity v
            ON v.user_id = e.user_id AND v.share_id = e.share_id AND v.link_id = e.link_id
            AND v.fingerprint = :space || '|' || e.fingerprint
        WHERE e.user_id = :userId AND e.share_id = :shareId AND e.name_blob IS NOT NULL
    """)
    abstract fun observeCounts(userId: UserId, shareId: String, space: String): Flow<EmbeddingCounts>

    @Query("DELETE FROM SearchEmbeddingEntity WHERE user_id = :userId")
    abstract suspend fun deleteAll(userId: UserId)

    companion object {
        fun fingerprint(space: String, nameFingerprint: String) = "$space|$nameFingerprint"
    }
}
