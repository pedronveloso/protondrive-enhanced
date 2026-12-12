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
import me.proton.core.drive.search.data.db.entity.RemovableLink
import me.proton.core.drive.search.data.db.entity.SearchDownloadedLinkEntity

@Dao
abstract class SearchDownloadedLinkDao : BaseDao<SearchDownloadedLinkEntity>() {

    @Query("SELECT EXISTS(SELECT 1 FROM SearchDownloadedLinkEntity WHERE user_id = :userId)")
    abstract suspend fun hasAny(userId: UserId): Boolean


    @Query("SELECT * FROM SearchDownloadedLinkEntity WHERE user_id = :userId")
    abstract suspend fun getAll(userId: UserId): List<SearchDownloadedLinkEntity>

    @Query("SELECT id FROM LinkEntity WHERE user_id = :userId AND share_id = :shareId AND id IN (:linkIds)")
    abstract suspend fun getStoredLinkIds(userId: UserId, shareId: String, linkIds: List<String>): List<String>

    /**
     * Downloaded links without local state, on themselves or below. A table that references links and holds
     * something the server cannot give back must be listed in "local_state".
     * Written for the SQLite of minSdk, which does not take several initial selects in a recursive table.
     */
    @Query("""
        WITH RECURSIVE
        local_state(share_id, link_id) AS (
            SELECT share_id, link_id FROM LinkOfflineEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM LinkDownloadStateEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM LinkDownloadFileSignatureVerificationFailedEntity
                WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM FileDownloadEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM ParentLinkDownloadEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM LinkTrashStateEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM TrashWorkEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM LinkSelectionEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM RecentlyAccessedEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM UploadStatsEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM AddToAlbumEntity WHERE user_id = :userId
            UNION SELECT album_share_id, album_id FROM AddToAlbumEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM DeviceEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM SharedByMeListingEntity WHERE user_id = :userId
            UNION SELECT share_id, link_id FROM LinkUploadEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM LinkUploadEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM UploadBulkEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM BackupConfigurationEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM BackupDuplicateEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM BackupErrorEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM BackupFileEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM BackupFolderEntity WHERE user_id = :userId
            UNION SELECT share_id, parent_id FROM InitialBackupEntity WHERE user_id = :userId
            UNION SELECT LinkEntity.share_id, LinkEntity.id FROM LinkEntity
                INNER JOIN ShareEntity ON
                    ShareEntity.user_id = LinkEntity.user_id AND ShareEntity.link_id = LinkEntity.id
                WHERE LinkEntity.user_id = :userId
        ),
        kept(share_id, link_id) AS (
            SELECT share_id, link_id FROM local_state WHERE link_id IS NOT NULL
            UNION
            SELECT LinkEntity.share_id, LinkEntity.parent_id FROM LinkEntity
                INNER JOIN kept ON LinkEntity.share_id = kept.share_id AND LinkEntity.id = kept.link_id
                WHERE LinkEntity.user_id = :userId AND LinkEntity.parent_id IS NOT NULL
        )
        SELECT LinkEntity.share_id AS share_id, LinkEntity.id AS link_id, LinkEntity.parent_id AS parent_id
        FROM SearchDownloadedLinkEntity
        INNER JOIN LinkEntity ON
            LinkEntity.user_id = SearchDownloadedLinkEntity.user_id AND
            LinkEntity.share_id = SearchDownloadedLinkEntity.share_id AND
            LinkEntity.id = SearchDownloadedLinkEntity.link_id
        WHERE SearchDownloadedLinkEntity.user_id = :userId
            AND NOT EXISTS (
                SELECT 1 FROM kept WHERE kept.share_id = LinkEntity.share_id AND kept.link_id = LinkEntity.id
            )
    """)
    abstract suspend fun getRemovableLinks(userId: UserId): List<RemovableLink>

    @Query("""
        UPDATE FolderMetadataEntity SET last_fetch_children_timestamp = NULL
        WHERE user_id = :userId AND share_id = :shareId AND link_id IN (:folderIds)
    """)
    abstract suspend fun resetFolderFetched(userId: UserId, shareId: String, folderIds: List<String>)

    @Query("DELETE FROM LinkEntity WHERE user_id = :userId AND share_id = :shareId AND id IN (:linkIds)")
    abstract suspend fun deleteLinks(userId: UserId, shareId: String, linkIds: List<String>)
}
