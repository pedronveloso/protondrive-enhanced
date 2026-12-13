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
import me.proton.core.drive.drivelink.domain.extension.isNameEncrypted
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.link.domain.extension.userId
import me.proton.core.drive.search.domain.entity.SearchFolderPath
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import javax.inject.Inject

/** Turns found ids into links with readable names, and says where each group of results is. */
class LoadSearchResults @Inject constructor(
    private val getDecryptedDriveLink: GetDecryptedDriveLink,
) {
    /** Folders already read, so that groups sharing ancestors do not read them twice. */
    class Cache {
        internal val folders = java.util.concurrent.ConcurrentHashMap<FolderId, Deferred<DriveLink.Folder?>>()
        internal val files = java.util.concurrent.ConcurrentHashMap<FileId, DriveLink>()
        internal val permits = Semaphore(PARALLEL_READS)
    }

    suspend operator fun invoke(groups: List<SearchResultGroup>, cache: Cache): List<SearchGroup> = coroutineScope {
        groups.map { group -> async { load(group, cache) } }.awaitAll().filterNotNull()
    }

    /** Like [invoke], but emits the groups read so far (in rank order) each time one more is ready. */
    fun stream(groups: List<SearchResultGroup>, cache: Cache): Flow<List<SearchGroup>> = channelFlow {
        // Nothing found: the previous results must go
        if (groups.isEmpty()) send(emptyList())
        val loaded = arrayOfNulls<SearchGroup>(groups.size)
        val lock = Mutex()
        groups.forEachIndexed { index, group ->
            launch {
                val result = load(group, cache)
                lock.withLock {
                    loaded[index] = result
                    send(loaded.filterNotNull())
                }
            }
        }
    }

    private suspend fun load(group: SearchResultGroup, cache: Cache): SearchGroup? = coroutineScope {
        val rows = group.results
            .map { result -> async { load(result.linkId, cache) } }
            .awaitAll()
            .filterNotNull()
        if (rows.isEmpty()) return@coroutineScope null
        val folder = group.folderId?.let { folderId -> folder(folderId, cache) }
        // The top folder is not shown as a folder: its group is "My files"
        val isTop = folder == null || folder.parentId == null
        SearchGroup(
            folder = folder.takeUnless { isTop },
            path = if (isTop || folder == null) "" else path(folder, cache),
            rows = rows,
        )
    }

    private suspend fun load(linkId: LinkId, cache: Cache): DriveLink? = when (linkId) {
        is FolderId -> folder(linkId, cache)
        is FileId -> cache.files[linkId] ?: cache.permits.withPermit {
            getDecryptedDriveLink(linkId, failOnDecryptionError = false).toResult().getOrNull()
        }?.also { cache.files[linkId] = it }
        else -> null
    }

    /**
     * One read per folder, even when many results ask for it at the same time.
     * A read that was cancelled (the search restarted) is forgotten, never left for others to wait on.
     */
    private suspend fun folder(folderId: FolderId, cache: Cache): DriveLink.Folder? {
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

    /** Folders above [folder], without the top folder and without [folder] itself. */
    private suspend fun path(folder: DriveLink.Folder, cache: Cache): String {
        val names = mutableListOf<String>()
        var parentId = folder.parentId as? FolderId
        while (parentId != null) {
            val parent = folder(parentId, cache) ?: break
            if (parent.parentId == null) break
            names.add(0, if (parent.isNameEncrypted) UNREADABLE else parent.name)
            parentId = parent.parentId as? FolderId
        }
        return SearchFolderPath.format(names)
    }

    private companion object {
        const val UNREADABLE = "…"
        const val PARALLEL_READS = 8
    }
}
