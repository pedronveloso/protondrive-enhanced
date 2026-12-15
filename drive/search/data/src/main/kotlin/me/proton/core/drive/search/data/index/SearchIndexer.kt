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

package me.proton.core.drive.search.data.index

import android.database.sqlite.SQLiteConstraintException
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.dao.SearchIndexEntryDao
import me.proton.core.drive.search.data.db.entity.PendingLink
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Brings the encrypted index in line with the links stored in the database, whatever put them there
 * (listing, events, local changes). Entries of deleted links disappear by cascade.
 */
class SearchIndexer @Inject constructor(
    private val db: SearchDatabase,
    private val keyProvider: SearchKeyProvider,
    private val cipher: SearchNameCipher,
    private val decryptor: SearchNameDecryptor,
) {
    /** Indexes every pending link of [shareId], returns how many entries were written. */
    suspend fun indexPending(userId: UserId, shareId: String): Int = index(userId, shareId) { limit ->
        db.searchIndexEntryDao.getPending(userId, shareId, MAX_ATTEMPTS, limit)
    }

    /**
     * Indexes the pending links from a page just stored by the crawler.
     * It does not replace [indexPending], which also finds what changed anywhere else.
     */
    suspend fun indexPendingPage(userId: UserId, shareId: String, linkIds: List<String>): Int =
        linkIds.chunked(BATCH_SIZE).sumOf { ids ->
            index(userId, shareId) { limit ->
                db.searchIndexEntryDao.getPendingInPage(userId, shareId, ids, MAX_ATTEMPTS, limit)
            }
        }

    private suspend fun index(
        userId: UserId,
        shareId: String,
        pending: suspend (limit: Int) -> List<PendingLink>,
    // Encrypting and decrypting names is heavy: it runs on a background dispatcher, whatever the caller
    ): Int = withContext(Dispatchers.Default) { lock.withLock {
        val key = keyProvider.get(userId) ?: run {
            // Entries written with a key that is gone cannot be read any more: start again
            db.searchIndexEntryDao.deleteAll(userId)
            db.searchEmbeddingDao.deleteAll(userId)
            keyProvider.getOrCreate(userId)
        }
        var written = 0
        while (true) {
            val batch = pending(BATCH_SIZE)
            if (batch.isEmpty()) return@withLock written
            val entries = batch.groupBy { link -> link.parentId }.flatMap { (parentId, links) ->
                val names = decryptor.decrypt(userId, shareId, parentId, links.map { link -> link.encryptedName })
                links.zip(names) { link, name -> entry(userId, shareId, link, name, key, cipher) }
            }
            val saved = save(entries)
            // Nothing could be written: the same links would come back for ever
            if (saved == 0) return@withLock written
            written += saved
        }
        @Suppress("UNREACHABLE_CODE")
        written
    } }

    private fun entry(
        userId: UserId,
        shareId: String,
        link: PendingLink,
        name: String?,
        key: javax.crypto.SecretKey,
        cipher: SearchNameCipher,
    ) = SearchIndexEntryEntity(
        userId = userId,
        shareId = shareId,
        linkId = link.linkId,
        fingerprint = SearchIndexEntryDao.fingerprint(link.hash, link.encryptedName),
        nameBlob = name?.let {
            cipher.encrypt(key, SearchNameCipher.associatedData(userId.id, shareId, link.linkId), name)
        },
        attempts = if (name == null) link.attempts + 1 else 0,
    )

    /** A link deleted since it was read would break a whole batch: skip such entries one by one. */
    private suspend fun save(entries: List<SearchIndexEntryEntity>): Int = try {
        db.searchIndexEntryDao.insertOrUpdate(*entries.toTypedArray())
        entries.size
    } catch (_: SQLiteConstraintException) {
        entries.count { entry ->
            runCatching { db.searchIndexEntryDao.insertOrUpdate(entry) }.isSuccess
        }
    }

    companion object {
        /** Indexing from the crawler and from the search screen must not run at the same time. */
        private val lock = Mutex()
        const val BATCH_SIZE = 200
        const val MAX_ATTEMPTS = 3
    }
}
