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

package me.proton.core.drive.search.data.db

import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.folder
import me.proton.core.drive.db.test.mainRootId
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.search.data.db.dao.SearchEmbeddingDao
import me.proton.core.drive.search.data.db.dao.SearchIndexEntryDao
import me.proton.core.drive.search.data.db.entity.SearchCrawlFolderEntity
import me.proton.core.drive.search.data.db.entity.SearchDownloadedLinkEntity
import me.proton.core.drive.search.data.db.entity.SearchEmbeddingEntity
import me.proton.core.drive.search.data.db.entity.SearchFileCounts
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity
import me.proton.core.drive.search.data.index.SearchIndexer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchDiagnosticsCountsTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val shareId = mainShareId.id
    private val rootId = mainRootId.id

    @Test
    fun countsFilesByCurrentFingerprintAndKeepsFailedNamesOutOfThePendingCount() = runTest {
        database.myFiles { folder("a-folder") }
        listOf("indexed", "wrong-space", "renamed", "failed", "new", "retrying").forEach { id ->
            db.driveLinkDao.insertOrUpdate(
                NullableLinkEntity(
                    userId = userId, shareId = shareId, id = id, parentId = rootId, type = 2L,
                    name = "encrypted-name-$id", signatureAddress = "",
                )
            )
        }
        index("indexed", blob = ByteArray(32))
        index("wrong-space", blob = ByteArray(24))
        index("renamed", name = "old-name", blob = ByteArray(16))
        index("failed", attempts = SearchIndexer.MAX_ATTEMPTS)
        index("retrying", attempts = 1)
        vector("indexed", "cpu")
        vector("wrong-space", "npu")
        vector("renamed", "cpu", name = "old-name")
        db.searchDownloadedLinkDao.insertOrIgnore(SearchDownloadedLinkEntity(userId, shareId, "new"))

        val counts = counts(now = 100L, space = "cpu")
        val files = counts.files
        val vectors = counts.vectors

        assertEquals(SearchFileCounts(discovered = 6L, indexed = 2L, failed = 1L), files)
        assertEquals(3L, files.pending)
        assertNotNull(vectors)
        assertEquals(1L, vectors?.ready)
        assertEquals(2L, vectors?.total)
        assertEquals(72L, counts.nameBytes)
        assertEquals(36L, counts.vectorBytes)
        assertEquals(1L, counts.trackedLinks)
        assertNull(counts(now = 100L).vectors)
    }

    @Test
    fun incompleteCrawlRemainsUnknownUntilRootAndDiscoveredFoldersAreListed() = runTest {
        database.myFiles { folder("pending-folder") }
        val dao = db.searchCrawlFolderDao

        val initial = counts(now = 100L).folders
        assertEquals(2L, initial.pending)
        assertFalse(initial.discoveryComplete)

        dao.insertOrUpdate(
            SearchCrawlFolderEntity(userId, shareId, rootId, 0, 50L, 0, 0L, 50L, lastSuccessfulUpdate = 50L),
            SearchCrawlFolderEntity(userId, shareId, "pending-folder", 0, null, 1, 120L, 60L),
        )
        val waiting = counts(now = 100L).folders
        assertEquals(1L, waiting.listed)
        assertEquals(1L, waiting.pending)
        assertEquals(1L, waiting.waitingForRetry)
        assertEquals(50L, waiting.lastSuccessfulUpdate)
        assertFalse(waiting.discoveryComplete)
        assertEquals(0L, counts(now = 120L).folders.waitingForRetry)

        dao.insertOrUpdate(
            SearchCrawlFolderEntity(userId, shareId, "pending-folder", 0, 130L, 0, 0L, 130L, lastSuccessfulUpdate = 130L),
        )
        val complete = counts(now = 140L).folders
        assertEquals(2L, complete.listed)
        assertTrue(complete.discoveryComplete)

        val other = counts(now = 140L, forUser = UserId("another-user"))
        assertFalse(other.folders.discoveryComplete)
        assertEquals(SearchFileCounts(0L, 0L, 0L), other.files)
        assertEquals(0L, other.nameBytes)
        assertEquals(0L, other.vectorBytes)
        assertEquals(0L, other.trackedLinks)
    }

    private suspend fun counts(now: Long, space: String? = null, forUser: UserId = userId) =
        db.searchCrawlFolderDao.getDiagnosticsCounts(forUser, shareId, rootId, now, SearchIndexer.MAX_ATTEMPTS, space)

    private suspend fun index(
        id: String,
        name: String = "encrypted-name-$id",
        blob: ByteArray? = null,
        attempts: Int = 0,
    ) = db.searchIndexEntryDao.insertOrUpdate(
        SearchIndexEntryEntity(userId, shareId, id, SearchIndexEntryDao.fingerprint("", name), blob, attempts),
    )

    private suspend fun vector(id: String, space: String, name: String = "encrypted-name-$id") =
        db.searchEmbeddingDao.insertOrUpdate(
            SearchEmbeddingEntity(
                userId, shareId, id,
                SearchEmbeddingDao.fingerprint(space, SearchIndexEntryDao.fingerprint("", name)),
                ByteArray(12),
            ),
        )
}
