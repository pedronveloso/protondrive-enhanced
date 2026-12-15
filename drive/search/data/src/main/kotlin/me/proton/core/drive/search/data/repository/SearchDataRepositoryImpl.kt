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

package me.proton.core.drive.search.data.repository

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.entity.SearchDownloadedLinkEntity
import me.proton.core.drive.search.data.engine.SearchNameCache
import me.proton.core.drive.search.domain.repository.SearchDataRepository
import javax.inject.Inject

class SearchDataRepositoryImpl @Inject constructor(
    private val db: SearchDatabase,
    private val nameCache: SearchNameCache,
) : SearchDataRepository {

    override suspend fun saveAndTrack(userId: UserId, linkIds: List<LinkId>, save: suspend () -> Unit) =
        db.inTransaction {
            val newLinks = linkIds
                .groupBy { linkId -> linkId.shareId.id }
                .mapValues { (shareId, links) ->
                    val ids = links.map { linkId -> linkId.id }
                    val stored = ids.chunked(CHUNK_SIZE).flatMap { chunk ->
                        db.searchDownloadedLinkDao.getStoredLinkIds(userId, shareId, chunk)
                    }
                    ids - stored.toSet()
                }
            save()
            newLinks.forEach { (shareId, ids) ->
                // Track only what save() actually stored: a missing row would violate the foreign key
                val saved = ids.chunked(CHUNK_SIZE).flatMap { chunk ->
                    db.searchDownloadedLinkDao.getStoredLinkIds(userId, shareId, chunk)
                }
                db.searchDownloadedLinkDao.insertOrIgnore(
                    *saved.map { id -> SearchDownloadedLinkEntity(userId, shareId, id) }.toTypedArray()
                )
            }
        }

    override suspend fun hasSearchData(userId: UserId): Boolean =
        db.searchDownloadedLinkDao.hasAny(userId) || db.searchIndexEntryDao.hasAny(userId) ||
            db.searchCrawlFolderDao.hasAny(userId) || db.searchKeyDao.hasAny(userId) ||
            db.searchEmbeddingDao.hasAny(userId)

    override suspend fun removeSearchData(userId: UserId) {
        nameCache.clear(userId)
        removeRows(userId)
    }

    private suspend fun removeRows(userId: UserId) = db.inTransaction {
        db.searchDownloadedLinkDao.getRemovableLinks(userId)
            .groupBy { link -> link.shareId }
            .forEach { (shareId, links) ->
                links.mapNotNull { link -> link.parentId }.distinct().chunked(CHUNK_SIZE).forEach { folderIds ->
                    // Their listing is about to be incomplete: have it fetched again when next opened
                    db.searchDownloadedLinkDao.resetFolderFetched(userId, shareId, folderIds)
                }
                links.map { link -> link.linkId }.chunked(CHUNK_SIZE).forEach { linkIds ->
                    db.searchDownloadedLinkDao.deleteLinks(userId, shareId, linkIds)
                }
            }
        // Rows of SearchDownloadedLinkEntity that remain belong to kept links, for a later removal
        db.searchIndexEntryDao.deleteAll(userId)
        db.searchEmbeddingDao.deleteAll(userId)
        db.searchCrawlFolderDao.deleteAll(userId)
        db.searchKeyDao.deleteAll(userId)
    }

    private companion object {
        /** Stays below the SQLite limit of host parameters per statement. */
        const val CHUNK_SIZE = 500
    }
}
