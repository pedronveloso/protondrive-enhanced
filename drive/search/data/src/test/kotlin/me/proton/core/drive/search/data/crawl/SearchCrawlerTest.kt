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

package me.proton.core.drive.search.data.crawl

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import me.proton.core.drive.base.domain.api.ProtonApiCode.NOT_EXISTS
import me.proton.core.drive.base.domain.entity.SaveAction
import me.proton.core.drive.base.domain.provider.ConfigurationProvider
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.folder.domain.repository.FolderRepository
import me.proton.core.drive.link.data.db.entity.LinkEntity
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.Link
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.link.domain.handler.LinkNotFoundHandler
import me.proton.core.drive.search.data.crawl.SearchCrawler.Outcome
import me.proton.core.drive.search.data.repository.SearchDataRepositoryImpl
import me.proton.core.drive.search.data.engine.SearchNameCache
import me.proton.core.network.domain.ApiException
import me.proton.core.network.domain.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchCrawlerTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val shareId = mainShareId.id

    /** What the server holds: folder id to its children. */
    private val server = mutableMapOf<String, List<LinkEntity>>()
    private val failing = mutableSetOf<String>()
    private val missing = mutableSetOf<String>()
    /** Folders deleted while their page is being stored. */
    private val deletedWhileListed = mutableSetOf<String>()
    private val requests = mutableListOf<Pair<String, Int>>()
    private val fetched = mutableListOf<String>()
    private val notFound = mutableListOf<String>()
    private var clock = 1_000_000L

    private val folderRepository = mockk<FolderRepository> {
        coEvery { fetchFolderChildren(any(), any(), any(), any(), any()) } answers {
            val folderId = firstArg<FolderId>().id
            val page = secondArg<Int>()
            val size = thirdArg<Int>()
            requests += folderId to page
            when (folderId) {
                in failing -> Result.failure(java.io.IOException("offline"))
                in missing -> Result.failure(
                    ApiException(ApiResult.Error.Http(422, "", ApiResult.Error.ProtonData(NOT_EXISTS, "")))
                )
                else -> {
                    val children = server[folderId].orEmpty().drop(page * size).take(size)
                    Result.success(
                        children.map { entity -> link(entity) } to SaveAction {
                            children.forEach { entity -> db.driveLinkDao.insertOrUpdate(entity) }
                            // The folder goes away between its page and the record of the crawl
                            if (folderId in deletedWhileListed) db.driveLinkDao.delete(userId, shareId, listOf(folderId))
                        }
                    )
                }
            }
        }
        coEvery { markFolderChildrenAsFetched(any()) } answers { fetched += firstArg<FolderId>().id }
    }
    private val linkNotFoundHandler = mockk<LinkNotFoundHandler> {
        coEvery { onLinkNotFound(any()) } coAnswers {
            val folderId = firstArg<FolderId>()
            notFound += folderId.id
            // The real handler removes the folder and what it holds
            db.driveLinkDao.delete(userId, shareId, listOf(folderId.id))
        }
    }
    private val configurationProvider = mockk<ConfigurationProvider> { every { uiPageSize } returns 2 }
    private val crawler by lazy {
        SearchCrawler(db, folderRepository, SearchDataRepositoryImpl(db, SearchNameCache()), linkNotFoundHandler, configurationProvider)
    }

    @Before
    fun setUp() = runTest {
        database.myFiles {}
    }

    private fun link(entity: LinkEntity): Link = mockk<Link.File> {
        every { id } returns me.proton.core.drive.link.domain.entity.FileId(mainShareId, entity.id)
    }

    private fun entity(id: String, parent: String, type: Long = 2L) =
        NullableLinkEntity(userId = userId, shareId = shareId, id = id, parentId = parent, type = type, signatureAddress = "")

    private suspend fun TestScope.crawl(
        canContinue: () -> Boolean = { true },
        onProgress: suspend (List<LinkId>) -> Unit = {},
    ) = crawler.crawl(
        userId, shareId, now = { clock }, pageDelayMs = 0, elapsedRealtime = { currentTime },
        canContinue = canContinue, onProgress = onProgress,
    )

    private suspend fun storedIds() =
        db.searchDownloadedLinkDao.getAll(userId).map { it.linkId }.toSet()

    @Test
    fun listsTheWholeTree() = runTest {
        server["root-id"] = listOf(entity("docs", "root-id", 1L), entity("a", "root-id"))
        server["docs"] = listOf(entity("b", "docs"), entity("deep", "docs", 1L))
        server["deep"] = listOf(entity("c", "deep"))

        assertEquals(Outcome.FINISHED, crawl())

        assertEquals(setOf("docs", "a", "b", "deep", "c"), storedIds())
        assertEquals(setOf("root-id", "docs", "deep"), fetched.toSet())
    }

    @Test
    fun pagesAreRequestedInOrderAndTheFolderIsMarkedOnce() = runTest {
        server["root-id"] = listOf(entity("a", "root-id"), entity("b", "root-id"), entity("c", "root-id"))

        crawl()

        assertEquals(listOf("root-id" to 0, "root-id" to 1), requests)
        assertEquals(listOf("root-id"), fetched)
        coVerify(exactly = 2) { folderRepository.fetchFolderChildren(any(), any(), any(), any(), false) }
    }

    @Test
    fun aStoppedCrawlResumesAtTheSavedPage() = runTest {
        server["root-id"] = listOf(entity("a", "root-id"), entity("b", "root-id"), entity("c", "root-id"))
        var pages = 0

        assertEquals(Outcome.INTERRUPTED, crawl(canContinue = { pages < 1 }, onProgress = { pages++ }))
        assertEquals(emptyList<String>(), fetched) // not complete yet
        requests.clear()
        assertEquals(Outcome.FINISHED, crawl())

        assertEquals(listOf("root-id" to 1), requests)
        assertEquals(setOf("a", "b", "c"), storedIds())
    }

    @Test
    fun anOldCursorStartsOverFromTheFirstPage() = runTest {
        server["root-id"] = listOf(entity("a", "root-id"), entity("b", "root-id"), entity("c", "root-id"))
        var pages = 0
        crawl(canContinue = { pages < 1 }, onProgress = { pages++ })
        requests.clear()

        clock += SearchCrawler.STALE_CURSOR_MS + 1
        crawl()

        assertEquals(listOf("root-id" to 0, "root-id" to 1), requests)
    }

    @Test
    fun aFailingFolderWaitsThenIsListedWhenItWorks() = runTest {
        server["root-id"] = listOf(entity("docs", "root-id", 1L))
        server["docs"] = listOf(entity("a", "docs"))
        failing += "docs"

        assertEquals(Outcome.RETRY_LATER, crawl())
        val row = db.searchCrawlFolderDao.getAll(userId).single { it.folderId == "docs" }
        assertEquals(1, row.attempts)
        assertEquals(clock + SearchCrawler.backoff(1), row.nextAttemptAt)

        requests.clear()
        assertEquals(Outcome.RETRY_LATER, crawl()) // still waiting
        assertEquals(emptyList<Pair<String, Int>>(), requests)

        failing.clear()
        clock += SearchCrawler.backoff(1)
        assertEquals(Outcome.FINISHED, crawl())
        assertTrue("a" in storedIds())
    }

    @Test
    fun aFailedPageAndItsRetryKeepTheLastSuccessfulPageTime() = runTest {
        val root = "root-id"
        server[root] = listOf(entity("a", root), entity("b", root), entity("c", root))
        val firstPageTime = clock

        assertEquals(Outcome.RETRY_LATER, crawl(onProgress = {
            clock++
            failing += root
        }))
        assertEquals(firstPageTime, lastSuccessfulUpdate(root))

        clock += SearchCrawler.backoff(1)
        assertEquals(Outcome.RETRY_LATER, crawl())
        assertEquals(firstPageTime, lastSuccessfulUpdate(root))

        failing.clear()
        clock += SearchCrawler.backoff(2)
        assertEquals(Outcome.FINISHED, crawl())
        assertEquals(clock, lastSuccessfulUpdate(root))
    }

    private suspend fun lastSuccessfulUpdate(rootId: String): Long? =
        db.searchCrawlFolderDao.getDiagnosticsCounts(userId, shareId, rootId, clock, maxAttempts = 3, space = null)
            .folders.lastSuccessfulUpdate

    @Test
    fun stopsAfterSeveralFailuresInARow() = runTest {
        server["root-id"] = (1..5).map { entity("f$it", "root-id", 1L) }
        (1..5).forEach { failing += "f$it" }

        assertEquals(Outcome.RETRY_LATER, crawl())

        // The root takes three pages, then three folders fail in a row and the run gives up
        assertEquals(3 + SearchCrawler.MAX_CONSECUTIVE_FAILURES, requests.size)
    }

    @Test
    fun aFolderThatNoLongerExistsIsHandled() = runTest {
        server["root-id"] = listOf(entity("gone", "root-id", 1L))
        missing += "gone"

        crawl()

        assertEquals(listOf("gone"), notFound)
    }

    @Test
    fun aFolderDeletedWhileItIsListedDoesNotStopTheCrawl() = runTest {
        server["root-id"] = listOf(entity("doomed", "root-id", 1L), entity("kept", "root-id", 1L))
        server["doomed"] = listOf(entity("x", "doomed"))
        server["kept"] = listOf(entity("y", "kept"))
        deletedWhileListed += "doomed"

        assertEquals(Outcome.FINISHED, crawl())

        assertEquals(true, "kept" in fetched)
        assertNull(db.searchCrawlFolderDao.getAll(userId).firstOrNull { it.folderId == "doomed" })
    }

    @Test
    fun trashedFoldersAreNotListed() = runTest {
        db.driveLinkDao.insertOrUpdate(entity("old", "root-id", 1L).copy(trashedTime = 1L))

        assertEquals(Outcome.FINISHED, crawl())

        assertEquals(listOf("root-id"), requests.map { it.first }.distinct())
        assertNull(db.searchCrawlFolderDao.getAll(userId).firstOrNull { it.folderId == "old" })
    }

    @Test
    fun reportsProgressAfterEveryPage() = runTest {
        server["root-id"] = listOf(entity("a", "root-id"), entity("b", "root-id"), entity("c", "root-id"))
        val pages = mutableListOf<List<String>>()

        crawl(onProgress = { links -> pages += links.map { it.id } })

        assertEquals(listOf(listOf("a", "b"), listOf("c")), pages)
    }

    @Test
    fun countsPageProcessingTimeTowardTheNextRequest() = runTest {
        server["root-id"] = (1..5).map { entity("f$it", "root-id") }
        val processingTimes = listOf(100L, 300L, 0L).iterator()
        val pages = mutableListOf<Long>()

        crawler.crawl(
            userId, shareId, now = { clock }, elapsedRealtime = { currentTime },
            onProgress = {
                pages += currentTime
                delay(processingTimes.next())
            },
        )

        assertEquals(listOf(0L, 250L, 550L), pages)
    }

    @Test
    fun statusCountsListedAndPendingFolders() = runTest {
        server["root-id"] = listOf(entity("docs", "root-id", 1L))
        server["docs"] = listOf(entity("a", "docs"))
        crawl()

        val status = db.searchCrawlFolderDao.observeStatus(userId, shareId).first()

        assertEquals(2, status.foldersListed)
        assertEquals(0, status.foldersPending)
        // Nothing was indexed by the crawl alone
        assertEquals(0, status.itemsIndexed)
    }

    @Test
    fun backoffGrowsAndIsCapped() {
        assertEquals(30_000L, SearchCrawler.backoff(1))
        assertEquals(60_000L, SearchCrawler.backoff(2))
        assertEquals(3_600_000L, SearchCrawler.backoff(50))
    }
}
