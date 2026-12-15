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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.proton.core.domain.entity.UserId
import java.util.concurrent.atomic.AtomicInteger
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchIndexerTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val shareId = mainShareId.id
    private val wrapper = FakeSearchKeyWrapper()
    private val decryptor = FakeSearchNameDecryptor()
    private val keyProvider by lazy { SearchKeyProvider(db, wrapper) }
    private val indexer by lazy { SearchIndexer(db, keyProvider, SearchNameCipher(), decryptor) }

    @Before
    fun setUp() = runTest {
        database.myFiles {}
    }

    private suspend fun link(id: String, name: String, parent: String = "root-id", type: Long = 2L) =
        db.driveLinkDao.insertOrUpdate(
            NullableLinkEntity(userId = userId, shareId = shareId, id = id, parentId = parent, type = type, signatureAddress = "", name = name)
        )

    private suspend fun entries() = db.searchIndexEntryDao.getAll(userId).associateBy { it.linkId }

    @Test
    fun indexesOnlyTheSavedPageThenTheFullPassFindsTheRest() = runTest {
        link("docs", "enc:Docs", type = 1L)
        link("in-docs", "enc:Taxes.pdf", parent = "docs")
        link("earlier-page", "enc:Older.pdf", parent = "docs")
        link("elsewhere", "enc:Photo.jpg")

        val written = indexer.indexPendingPage(userId, shareId, listOf("in-docs", "missing"))

        assertEquals(1, written)
        assertEquals(setOf("in-docs"), entries().keys)
        assertEquals(3, indexer.indexPending(userId, shareId))
        assertEquals(setOf("docs", "in-docs", "earlier-page", "elsewhere"), entries().keys)
    }

    @Test
    fun indexesNewLinksButNotTheRoot() = runTest {
        link("a", "enc:Report.pdf")
        link("b", "enc:Photos", type = 1L)

        val written = indexer.indexPending(userId, shareId)

        assertEquals(2, written)
        assertEquals(setOf("a", "b"), entries().keys)
    }

    @Test
    fun theStoredNameIsEncrypted() = runTest {
        link("a", "enc:Report.pdf")

        indexer.indexPending(userId, shareId)

        val blob = entries().getValue("a").nameBlob!!
        assertEquals(false, String(blob).contains("Report"))
    }

    @Test
    fun anUpToDateIndexIsLeftAlone() = runTest {
        link("a", "enc:Report.pdf")
        indexer.indexPending(userId, shareId)
        val calls = decryptor.calls

        assertEquals(0, indexer.indexPending(userId, shareId))
        assertEquals(calls, decryptor.calls)
    }

    @Test
    fun aRenamedLinkIsIndexedAgain() = runTest {
        link("a", "enc:Report.pdf")
        indexer.indexPending(userId, shareId)
        val before = entries().getValue("a")

        link("a", "enc:report.pdf") // only the case changes

        assertEquals(1, indexer.indexPending(userId, shareId))
        assertEquals(false, before.fingerprint == entries().getValue("a").fingerprint)
    }

    @Test
    fun namesOfOneParentAreDecryptedTogether() = runTest {
        link("a", "enc:A")
        link("b", "enc:B")
        link("c", "enc:C")

        indexer.indexPending(userId, shareId)

        assertEquals(1, decryptor.calls)
    }

    @Test
    fun aNameThatCannotBeDecryptedIsRetriedThenGivenUp() = runTest {
        link("a", "unreadable")

        indexer.indexPending(userId, shareId)

        val entry = entries().getValue("a")
        assertNull(entry.nameBlob)
        assertEquals(SearchIndexer.MAX_ATTEMPTS, entry.attempts)
        assertEquals(SearchIndexer.MAX_ATTEMPTS, decryptor.calls)
        assertEquals(0, indexer.indexPending(userId, shareId))
    }

    @Test
    fun aDeletedLinkLosesItsEntry() = runTest {
        link("a", "enc:A")
        indexer.indexPending(userId, shareId)

        db.driveLinkDao.delete(userId, shareId, listOf("a"))

        assertEquals(emptyMap<String, SearchIndexEntryEntity>(), entries())
    }

    @Test
    fun aLostKeyRebuildsTheIndex() = runTest {
        link("a", "enc:A")
        indexer.indexPending(userId, shareId)
        val oldBlob = entries().getValue("a").nameBlob

        // After a restart the stored key can no longer be unwrapped (key store reset, restored backup)
        wrapper.broken = true
        val restartedProvider = SearchKeyProvider(db, wrapper)
        SearchIndexer(db, restartedProvider, SearchNameCipher(), decryptor).indexPending(userId, shareId)
        wrapper.broken = false

        val blob = entries().getValue("a").nameBlob!!
        assertEquals(false, oldBlob.contentEquals(blob))
        val newKey = restartedProvider.get(userId)!!
        assertEquals("A", SearchNameCipher().decrypt(newKey, SearchNameCipher.associatedData(userId.id, shareId, "a"), blob))
    }

    @Test
    fun twoPassesAtTheSameTimeRunOneAfterTheOtherAndIndexEachLinkOnce() = runTest {
        link("a", "enc:A")
        link("b", "enc:B")
        val active = AtomicInteger()
        val most = AtomicInteger()
        val slow = object : SearchNameDecryptor {
            override suspend fun decrypt(userId: UserId, shareId: String, parentId: String, encryptedNames: List<String>): List<String?> {
                most.set(maxOf(most.get(), active.incrementAndGet()))
                delay(100)
                active.decrementAndGet()
                return encryptedNames.map { name -> name.removePrefix("enc:") }
            }
        }
        val slowIndexer = SearchIndexer(db, keyProvider, SearchNameCipher(), slow)

        val written = listOf(
            async { slowIndexer.indexPending(userId, shareId) },
            async { slowIndexer.indexPending(userId, shareId) },
        ).awaitAll()

        assertEquals(1, most.get())
        assertEquals(2, written.sum())
        assertEquals(setOf("a", "b"), entries().keys)
    }

    @Test
    fun aBatchThatCannotBeWrittenEndsThePass() = runTest {
        link("a", "enc:A")
        // The link goes away while its name is being decrypted, so nothing can be stored for it
        val deleting = object : SearchNameDecryptor {
            override suspend fun decrypt(userId: UserId, shareId: String, parentId: String, encryptedNames: List<String>): List<String?> {
                db.driveLinkDao.delete(userId, shareId, listOf("a"))
                return encryptedNames.map { name -> name.removePrefix("enc:") }
            }
        }

        // Real time: the pass runs on another dispatcher, a virtual timeout would fire at once
        val written = withContext(Dispatchers.Default.limitedParallelism(1)) {
            withTimeout(10_000) {
                SearchIndexer(db, keyProvider, SearchNameCipher(), deleting).indexPending(userId, shareId)
            }
        }

        assertEquals(0, written)
        assertEquals(emptySet<String>(), entries().keys)
    }
}
