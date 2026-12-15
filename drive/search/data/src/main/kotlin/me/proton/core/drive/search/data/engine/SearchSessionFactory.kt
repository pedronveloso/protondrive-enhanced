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
import me.proton.core.drive.search.data.embedding.SearchEmbeddingIndexer
import me.proton.core.drive.search.data.embedding.SearchVector
import me.proton.core.drive.search.domain.entity.SearchMatch
import me.proton.core.drive.search.domain.entity.SearchQueryVector
import me.proton.core.drive.search.domain.entity.SearchScore
import me.proton.core.drive.search.domain.entity.SearchMatcher
import me.proton.core.drive.search.domain.entity.SearchResult
import me.proton.core.drive.search.domain.entity.SearchFolderPath
import me.proton.core.drive.search.domain.entity.SearchResultGrouper
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.entity.SearchText
import me.proton.core.drive.share.domain.entity.ShareId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.crypto.SecretKey
import javax.inject.Inject

/**
 * Decrypts the index of a share into memory, leaving out anything in the trash or below a trashed folder.
 * Names decrypted before are taken from [SearchNameCache] while their fingerprint is unchanged, so a refresh
 * only decrypts what is new or renamed. The links themselves are always read from the database.
 */
class SearchSessionFactory @Inject constructor(
    private val db: SearchDatabase,
    private val keyProvider: SearchKeyProvider,
    private val cipher: SearchNameCipher,
    private val nameCache: SearchNameCache,
) {
    private val lock = Mutex()

    /**
     * Decrypting every name is heavy: it runs on a background dispatcher, whatever the caller. With a vector
     * [space], the vectors of that space are read too, for names to be found by meaning.
     */
    suspend fun create(userId: UserId, shareId: String, space: String? = null): SearchSession =
        withContext(Dispatchers.Default) {
            lock.withLock { build(userId, shareId, space) }
        }

    private suspend fun build(userId: UserId, shareId: String, space: String?): SearchSession {
        val key = keyProvider.get(userId) ?: run {
            nameCache.clear(userId)
            return EmptySession
        }
        val links = db.searchIndexEntryDao.getIndexedLinks(userId, shareId)
        val byId = links.associateBy { link -> link.linkId }
        val trashed = HashMap<String, Boolean>()
        fun isTrashed(link: IndexedLink): Boolean = trashed.getOrPut(link.linkId) {
            link.trashedTime != null || link.parentId?.let(byId::get)?.let(::isTrashed) == true
        }
        val visible = links.filter { link -> link.hasName && link.parentId != null && !isTrashed(link) }

        val cached = nameCache.get(userId, shareId)
        val known = HashMap<String, SearchNameCache.Name>(visible.size)
        val missing = ArrayList<IndexedLink>()
        visible.forEach { link ->
            val name = cached[link.linkId]?.takeIf { it.fingerprint == link.fingerprint }
            if (name != null) known[link.linkId] = name else missing += link
        }
        val types = byId.mapValues { (_, link) -> link.type }
        missing.map { link -> link.linkId }.chunked(NAMES_PER_QUERY).forEach { ids ->
            db.searchIndexEntryDao.getNames(userId, shareId, ids).forEach { indexed ->
                val name = runCatching {
                    cipher.decrypt(
                        key,
                        SearchNameCipher.associatedData(userId.id, shareId, indexed.linkId),
                        indexed.nameBlob,
                    )
                }.getOrNull() ?: return@forEach
                known[indexed.linkId] = SearchNameCache.Name(
                    fingerprint = indexed.fingerprint,
                    normalized = SearchText.normalize(name),
                    folderName = name.takeIf { types[indexed.linkId] == FOLDER_TYPE },
                )
            }
        }
        val vectors = space?.let { vectors(userId, shareId, key, space) }.orEmpty()
        nameCache.put(userId, shareId, known, vectors = vectors)
        val entries = visible.mapNotNull { link ->
            known[link.linkId]?.let { name ->
                Entry(link, name.normalized, name.folderName, vectors[link.linkId]?.values)
            }
        }
        return InMemorySearchSession(ShareId(userId, shareId), entries, space)
    }

    private suspend fun vectors(
        userId: UserId,
        shareId: String,
        key: SecretKey,
        space: String,
    ): Map<String, SearchNameCache.Vector> {
        val cached = nameCache.vectors(userId, shareId)
        val vectors = HashMap<String, SearchNameCache.Vector>()
        db.searchEmbeddingDao.getVectors(userId, shareId, space).forEach { stored ->
            val known = cached[stored.linkId]?.takeIf { it.fingerprint == stored.fingerprint }
            val vector = known ?: runCatching {
                SearchNameCache.Vector(
                    fingerprint = stored.fingerprint,
                    values = cipher.decryptBytes(
                        key,
                        SearchEmbeddingIndexer.vectorData(
                            SearchNameCipher.associatedData(userId.id, shareId, stored.linkId)
                        ),
                        stored.vectorBlob,
                    ),
                )
            }.getOrNull() ?: return@forEach
            vectors[stored.linkId] = vector
        }
        return vectors
    }

    /** [folderName] is kept for folders only: it is what the path of a result is made of. */
    internal class Entry(
        val link: IndexedLink,
        val normalizedName: String,
        val folderName: String? = null,
        val vector: ByteArray? = null,
    ) {
        /** Differs after a rename (the fingerprint), a move or a change of the link. */
        val version: String = "${link.fingerprint}|${link.parentId}|${link.lastModified}"
    }

    private object EmptySession : SearchSession {
        override fun search(query: String, vector: SearchQueryVector?): List<SearchResultGroup> = emptyList()
    }

    private class InMemorySearchSession(
        private val shareId: ShareId,
        private val entries: List<Entry>,
        /** The space of the vectors of [entries]. */
        private val space: String?,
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

        override fun search(query: String, vector: SearchQueryVector?): List<SearchResultGroup> {
            val terms = SearchText.terms(query)
            if (terms.isEmpty()) return emptyList()
            // A model that moved to other hardware since the session was opened has nothing to compare with
            val meaning = vector?.takeIf { it.space == space }
            val matched = mutableListOf<SearchResult>()
            val related = mutableListOf<SearchResult>()
            entries.forEach { entry ->
                val match = SearchMatcher.match(entry.normalizedName, terms)
                val similarity = meaning?.let { query ->
                    entry.vector?.let { stored -> SearchVector.similarity(query.values, stored) }
                }
                val strength = similarity?.let { meaning.strength(it) } ?: 0f
                if (match != null) {
                    matched += result(entry, match, strength)
                } else if (strength > 0f) {
                    related += result(entry, SearchMatch.RELATED, strength)
                }
            }
            val closest = related.sortedByDescending { result -> result.score }.take(MAX_RELATED)
            return SearchResultGrouper.group(matched + closest).map { group ->
                group.copy(folderVersion = group.folderId?.let { id -> folders[id.id]?.version }.orEmpty())
            }
        }

        private fun result(entry: Entry, match: SearchMatch, strength: Float) = SearchResult(
            linkId = if (entry.link.type == FOLDER_TYPE) {
                FolderId(shareId, entry.link.linkId)
            } else {
                FileId(shareId, entry.link.linkId)
            },
            parentId = entry.link.parentId?.let { parentId -> FolderId(shareId, parentId) },
            match = match,
            modified = entry.link.lastModified,
            version = entry.version,
            score = SearchScore.of(match, strength),
        )
    }

    private companion object {
        const val FOLDER_TYPE = 1L
        const val MAX_DEPTH = 64
        /** Past the closest ones, meaning alone only adds noise. */
        const val MAX_RELATED = 30
        /** Stays below the SQLite limit of host parameters per statement. */
        const val NAMES_PER_QUERY = 500
    }
}
