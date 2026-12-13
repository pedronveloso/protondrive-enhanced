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

package me.proton.core.drive.search.data.engine

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.entity.IndexedLink
import me.proton.core.drive.search.domain.entity.SearchMatcher
import me.proton.core.drive.search.domain.entity.SearchResult
import me.proton.core.drive.search.domain.entity.SearchFolderPath
import me.proton.core.drive.search.domain.entity.SearchResultGrouper
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.entity.SearchText
import me.proton.core.drive.share.domain.entity.ShareId
import javax.inject.Inject

/** Decrypts the index of a share into memory, leaving out anything in the trash or below a trashed folder. */
class SearchSessionFactory @Inject constructor(
    private val db: SearchDatabase,
    private val keyProvider: SearchKeyProvider,
    private val cipher: SearchNameCipher,
) {
    suspend fun create(userId: UserId, shareId: String): SearchSession {
        val key = keyProvider.get(userId) ?: return EmptySession
        val links = db.searchIndexEntryDao.getIndexedLinks(userId, shareId)
        val byId = links.associateBy { link -> link.linkId }
        val trashed = HashMap<String, Boolean>()
        fun isTrashed(link: IndexedLink): Boolean = trashed.getOrPut(link.linkId) {
            link.trashedTime != null || link.parentId?.let(byId::get)?.let(::isTrashed) == true
        }
        val entries = links.mapNotNull { link ->
            val blob = link.nameBlob
            if (blob == null || link.parentId == null || isTrashed(link)) return@mapNotNull null
            val name = runCatching {
                cipher.decrypt(key, SearchNameCipher.associatedData(userId.id, shareId, link.linkId), blob)
            }.getOrNull() ?: return@mapNotNull null
            Entry(link, SearchText.normalize(name), name.takeIf { link.type == FOLDER_TYPE })
        }
        return InMemorySearchSession(ShareId(userId, shareId), entries)
    }

    /** [folderName] is kept for folders only: it is what the path of a result is made of. */
    internal class Entry(val link: IndexedLink, val normalizedName: String, val folderName: String? = null)

    private object EmptySession : SearchSession {
        override fun search(query: String): List<SearchResultGroup> = emptyList()
    }

    private class InMemorySearchSession(
        private val shareId: ShareId,
        private val entries: List<Entry>,
    ) : SearchSession {

        private val folders: Map<String, Entry> = entries
            .filter { entry -> entry.folderName != null }
            .associateBy { entry -> entry.link.linkId }

        override fun path(folderId: String): String {
            val names = mutableListOf<String>()
            // The folder itself is not part of its path, the top folder has no name in the index
            var parent = folders[folderId]?.link?.parentId?.let(folders::get)
            while (parent != null && names.size <= MAX_DEPTH) {
                names.add(0, parent.folderName.orEmpty())
                parent = parent.link.parentId?.let(folders::get)
            }
            return SearchFolderPath.format(names)
        }

        override fun search(query: String): List<SearchResultGroup> {
            val terms = SearchText.terms(query)
            if (terms.isEmpty()) return emptyList()
            val results = entries.mapNotNull { entry ->
                SearchMatcher.match(entry.normalizedName, terms)?.let { match ->
                    SearchResult(
                        linkId = if (entry.link.type == FOLDER_TYPE) {
                            FolderId(shareId, entry.link.linkId)
                        } else {
                            FileId(shareId, entry.link.linkId)
                        },
                        parentId = entry.link.parentId?.let { parentId -> FolderId(shareId, parentId) },
                        match = match,
                        modified = entry.link.lastModified,
                    )
                }
            }
            return SearchResultGrouper.group(results)
        }
    }

    private companion object {
        const val FOLDER_TYPE = 1L
        const val MAX_DEPTH = 64
    }
}
