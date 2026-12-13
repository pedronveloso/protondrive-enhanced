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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.drivelink.crypto.domain.usecase.GetDecryptedDriveLink
import me.proton.core.drive.drivelink.domain.entity.DriveLink
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.extension.userId
import me.proton.core.drive.search.domain.entity.SearchResult
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import javax.inject.Inject

/** Turns found ids into links with readable names, and says where each group of results is. */
class LoadSearchResults @Inject constructor(
    private val getDecryptedDriveLink: GetDecryptedDriveLink,
) {
    /**
     * Links already read, so that groups sharing a folder do not read it twice and a refreshed index does not
     * read everything again. An entry is kept only for the [SearchResult.version] it was read for: a link
     * renamed or moved since is read again.
     */
    class Cache {
        internal val folders = java.util.concurrent.ConcurrentHashMap<FolderId, Deferred<DriveLink.Folder?>>()
        internal val folderVersions = java.util.concurrent.ConcurrentHashMap<FolderId, String>()
        internal val files = java.util.concurrent.ConcurrentHashMap<FileId, Versioned>()
        internal val permits = Semaphore(PARALLEL_READS)

        internal class Versioned(val version: String, val link: DriveLink)
    }

    /**
     * @param pathOf where a folder is, as a short path (the search index knows it, no reading needed)
     */
    suspend operator fun invoke(
        groups: List<SearchResultGroup>,
        cache: Cache,
        pathOf: (FolderId) -> String,
    ): List<SearchGroup> = coroutineScope {
        groups.map { group -> async { load(group, cache, pathOf) } }.awaitAll().filterNotNull()
    }

    /** Like [invoke], but emits the groups read so far (in rank order) each time one more is ready. */
    fun stream(
        groups: List<SearchResultGroup>,
        cache: Cache,
        pathOf: (FolderId) -> String,
    ): Flow<List<SearchGroup>> = channelFlow {
        // Nothing found: the previous results must go
        if (groups.isEmpty()) send(emptyList())
        val loaded = arrayOfNulls<SearchGroup>(groups.size)
        val lock = Mutex()
        groups.mapIndexed { index, group ->
            launch {
                val result = load(group, cache, pathOf) ?: return@launch
                lock.withLock {
                    loaded[index] = result
                    send(loaded.filterNotNull())
                }
            }
        }.joinAll()
        // Every group was found but none could be read: the previous results must go as well
        if (groups.isNotEmpty() && loaded.all { it == null }) send(emptyList())
    }

    private suspend fun load(group: SearchResultGroup, cache: Cache, pathOf: (FolderId) -> String): SearchGroup? =
        coroutineScope {
            // The folder is read together with the rows, so that groups at the top are ready first
            val folderRead = group.folderId?.let { id -> async { folder(id, group.folderVersion, cache) } }
            val rows = group.results
                .map { result -> async { load(result, cache) } }
                .awaitAll()
                .filterNotNull()
            val folderId = group.folderId
            val folder = folderRead?.await()
            if (rows.isEmpty()) return@coroutineScope null
            // The top folder is not shown as a folder: its group is "My files"
            val isTop = folder == null || folder.parentId == null
            SearchGroup(
                folder = folder.takeUnless { isTop },
                path = if (isTop || folderId == null) "" else pathOf(folderId),
                rows = rows,
            )
        }

    private suspend fun load(result: SearchResult, cache: Cache): DriveLink? = when (val linkId = result.linkId) {
        is FolderId -> folder(linkId, result.version, cache)
        is FileId -> cache.files[linkId]?.takeIf { cached -> cached.version == result.version }?.link
            ?: cache.permits.withPermit {
                getDecryptedDriveLink(linkId, failOnDecryptionError = false).toResult().getOrNull()
            }?.also { link -> cache.files[linkId] = Cache.Versioned(result.version, link) }
        else -> null
    }

    /**
     * One read per folder, even when many results ask for it at the same time.
     * A read that was cancelled (the search restarted) is forgotten, never left for others to wait on.
     */
    private suspend fun folder(folderId: FolderId, version: String, cache: Cache): DriveLink.Folder? {
        // Read for another version of the folder (renamed, moved): forget it
        val known = cache.folderVersions.put(folderId, version)
        if (known != null && known != version) cache.folders.remove(folderId)
        while (true) {
            val mine = CompletableDeferred<DriveLink.Folder?>()
            val existing = cache.folders.putIfAbsent(folderId, mine)
            if (existing == null) {
                try {
                    val link = cache.permits.withPermit {
                        getDecryptedDriveLink(folderId.userId, folderId, failOnDecryptionError = false)
                            .toResult()
                            .getOrNull()
                    }
                    mine.complete(link)
                    return link
                } catch (e: Throwable) {
                    cache.folders.remove(folderId, mine)
                    mine.cancel()
                    throw e
                }
            }
            try {
                return existing.await()
            } catch (e: CancellationException) {
                // Either we were cancelled, or the reader was: in the second case read it ourselves
                currentCoroutineContext().ensureActive()
                cache.folders.remove(folderId, existing)
            }
        }
    }

    private companion object {
        const val PARALLEL_READS = 8
    }
}
