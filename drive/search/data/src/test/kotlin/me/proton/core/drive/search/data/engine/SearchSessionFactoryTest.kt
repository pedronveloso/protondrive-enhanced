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

import kotlinx.coroutines.test.runTest
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.index.FakeSearchKeyWrapper
import me.proton.core.drive.search.data.index.FakeSearchNameDecryptor
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.domain.entity.SearchMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchSessionFactoryTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val shareId = mainShareId.id
    private val keyProvider by lazy { SearchKeyProvider(db, FakeSearchKeyWrapper()) }
    private val cipher = SearchNameCipher()
    private val indexer by lazy { SearchIndexer(db, keyProvider, cipher, FakeSearchNameDecryptor()) }
    private val nameCache = SearchNameCache()
    private val factory by lazy { SearchSessionFactory(db, keyProvider, cipher, nameCache) }

    @Before
    fun setUp() = runTest {
        database.myFiles {}
    }

    private suspend fun link(id: String, name: String, parent: String = "root-id", type: Long = 2L, trashed: Boolean = false) =
        db.driveLinkDao.insertOrUpdate(
            NullableLinkEntity(userId = userId, shareId = shareId, id = id, parentId = parent, type = type, signatureAddress = "", name = "enc:$name")
                .let { entity -> if (trashed) entity.copy(trashedTime = 1L) else entity }
        )

    private suspend fun search(query: String): List<List<String>> {
        indexer.indexPending(userId, shareId)
        return factory.create(userId, shareId).search(query).map { group -> group.results.map { it.linkId.id } }
    }

    @Test
    fun findsByNameIgnoringCaseAndAccents() = runTest {
        link("a", "Résumé 2024.pdf")

        assertEquals(listOf(listOf("a")), search("RESUME"))
    }

    @Test
    fun findsFilesAndFolders() = runTest {
        link("folder", "Reports", type = 1L)
        link("file", "Annual report.pdf", parent = "folder")

        val groups = search("report")

        assertEquals(setOf("folder", "file"), groups.flatten().toSet())
        assertEquals(2, groups.size) // the file is grouped under "folder", the folder under the root
    }

    @Test
    fun filesOfOneFolderShareAGroup() = runTest {
        link("folder", "Docs", type = 1L)
        link("a", "budget 2023.xlsx", parent = "folder")
        link("b", "budget 2024.xlsx", parent = "folder")

        assertEquals(listOf(2), search("budget").map { it.size })
    }

    @Test
    fun saysWhereAFolderIsFromTheIndexAlone() = runTest {
        link("docs", "Docs", type = 1L)
        link("taxes", "Taxes", parent = "docs", type = 1L)
        link("y2024", "2024", parent = "taxes", type = 1L)
        indexer.indexPending(userId, shareId)

        val session = factory.create(userId, shareId)

        assertEquals("Docs / Taxes", session.path("y2024"))
        assertEquals("Docs", session.path("taxes"))
        assertEquals("", session.path("docs"))
        assertEquals("", session.path("unknown"))
    }

    @Test
    fun aTrashedLinkIsNotFound() = runTest {
        link("a", "budget.xlsx", trashed = true)

        assertEquals(emptyList<List<String>>(), search("budget"))
    }

    @Test
    fun anythingBelowATrashedFolderIsNotFound() = runTest {
        link("folder", "Old", type = 1L, trashed = true)
        link("inner", "Deeper", parent = "folder", type = 1L)
        link("a", "budget.xlsx", parent = "inner")

        assertEquals(emptyList<List<String>>(), search("budget"))
    }

    @Test
    fun theRootFolderIsNotAResult() = runTest {
        assertEquals(emptyList<List<String>>(), search("root"))
    }

    @Test
    fun aBlankQueryFindsNothing() = runTest {
        link("a", "budget.xlsx")

        assertEquals(emptyList<List<String>>(), search("   "))
    }

    @Test
    fun withoutAKeyThereIsNothingToFind() = runTest {
        link("a", "budget.xlsx")
        indexer.indexPending(userId, shareId)
        db.searchKeyDao.deleteAll(userId)

        assertTrue(factory.create(userId, shareId).search("budget").isEmpty())
    }

    @Test
    fun bestMatchComesFirst() = runTest {
        link("sub", "Prepared.pdf")
        link("prefix", "Report.pdf", parent = "root-id")
        link("folder", "Misc", type = 1L)
        link("word", "Annual report.pdf", parent = "folder")

        val results = factory.also { indexer.indexPending(userId, shareId) }.create(userId, shareId).search("rep")

        assertEquals(SearchMatch.PREFIX, results.first().results.first().match)
    }

    @Test
    fun aRefreshDecryptsOnlyWhatChanged() = runTest {
        link("a", "Alpha.pdf")
        link("b", "Beta.pdf")
        indexer.indexPending(userId, shareId)
        factory.create(userId, shareId)
        val before = nameCache.get(userId, shareId)

        link("c", "Gamma.pdf")
        indexer.indexPending(userId, shareId)
        val session = factory.create(userId, shareId)
        val after = nameCache.get(userId, shareId)

        // Same objects: they were not decrypted again
        assertTrue(before.getValue("a") === after.getValue("a"))
        assertTrue(before.getValue("b") === after.getValue("b"))
        assertEquals(setOf("a", "b", "c"), after.keys)
        assertEquals(listOf(listOf("c")), session.search("gamma").map { group -> group.results.map { it.linkId.id } })
    }

    @Test
    fun aRenamedLinkIsDecryptedAgain() = runTest {
        link("a", "Alpha.pdf")
        indexer.indexPending(userId, shareId)
        factory.create(userId, shareId)

        link("a", "Omega.pdf")
        indexer.indexPending(userId, shareId)
        val session = factory.create(userId, shareId)

        assertEquals(emptyList<List<String>>(), session.search("alpha").map { group -> group.results.map { it.linkId.id } })
        assertEquals(listOf(listOf("a")), session.search("omega").map { group -> group.results.map { it.linkId.id } })
    }

    @Test
    fun aDeletedLinkLeavesTheCache() = runTest {
        link("a", "Alpha.pdf")
        link("b", "Beta.pdf")
        indexer.indexPending(userId, shareId)
        factory.create(userId, shareId)

        db.driveLinkDao.delete(userId, shareId, listOf("b"))
        factory.create(userId, shareId)

        assertEquals(setOf("a"), nameCache.get(userId, shareId).keys)
    }

    @Test
    fun theCacheIsEmptiedWhenTheKeyIsGone() = runTest {
        link("a", "Alpha.pdf")
        indexer.indexPending(userId, shareId)
        factory.create(userId, shareId)

        db.searchKeyDao.deleteAll(userId)

        assertEquals(emptyList<Any>(), factory.create(userId, shareId).search("alpha"))
        assertEquals(emptySet<String>(), nameCache.get(userId, shareId).keys)
    }

    @Test
    fun theVersionOfAResultChangesWithARenameOrAMove() = runTest {
        link("docs", "Docs", type = 1L)
        link("a", "Alpha.pdf")
        indexer.indexPending(userId, shareId)
        suspend fun version() = factory.create(userId, shareId).search("alpha").single().results.single().version

        val first = version()
        assertEquals(first, version())

        link("a", "Alpha two.pdf")
        indexer.indexPending(userId, shareId)
        val renamed = version()
        assertTrue(first != renamed)

        link("a", "Alpha two.pdf", parent = "docs")
        indexer.indexPending(userId, shareId)
        assertTrue(renamed != version())
    }
}
