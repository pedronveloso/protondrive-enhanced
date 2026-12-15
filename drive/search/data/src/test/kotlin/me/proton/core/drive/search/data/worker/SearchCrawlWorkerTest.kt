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

package me.proton.core.drive.search.data.worker

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.arch.DataResult
import me.proton.core.domain.arch.ResponseSource
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.notification.domain.entity.NotificationId
import me.proton.core.drive.search.data.crawl.SearchCrawler
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SearchIndexingNotifier
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.share.domain.entity.Share
import me.proton.core.drive.share.domain.entity.ShareId
import me.proton.core.drive.share.domain.usecase.GetMainShare
import me.proton.core.drive.worker.data.usecase.TransferDataNotifier
import me.proton.core.presentation.app.AppLifecycleProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchCrawlWorkerTest {

    private val userId = UserId("user")
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private var enabled = true
    private val crawler = mockk<SearchCrawler>()
    private val indexer = mockk<SearchIndexer> { coEvery { indexPending(any(), any()) } returns 0 }
    private val notifier = mockk<SearchIndexingNotifier>(relaxed = true)
    private val manager = mockk<SearchIndexingManager>(relaxed = true)
    private val smartSearchIndex = mockk<SmartSearchIndex>(relaxed = true)
    private val settings = mockk<SearchSettings> {
        every { enabled(userId) } answers { flowOf(enabled) }
    }
    private val share = mockk<Share> { every { id } returns ShareId(userId, "share") }
    private val getMainShare = mockk<GetMainShare> {
        every { this@mockk(userId) } returns flowOf(DataResult.Success(ResponseSource.Local, share))
    }
    private val notification = mockk<Notification>()
    private val notificationId = mockk<NotificationId> { every { id } returns 7 }
    private val transferDataNotifier = mockk<TransferDataNotifier> {
        every { this@mockk(userId, Event.TransferData) } returns
            Result.success<Pair<NotificationId, Notification>>(notificationId to notification)
    }
    private val appLifecycleProvider = mockk<AppLifecycleProvider> {
        every { state } returns MutableStateFlow(AppLifecycleProvider.State.Background)
    }

    private fun worker(attempt: Int = 0) = TestListenableWorkerBuilder<SearchCrawlWorker>(
        context,
        inputData = workDataOf(SearchCrawlWorker.KEY_USER_ID to userId.id),
    ).setRunAttemptCount(attempt).setWorkerFactory(object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
            SearchCrawlWorker(
                appContext, workerParameters, getMainShare, crawler, indexer, settings, notifier, manager, smartSearchIndex,
                db = mockk(), transferDataNotifier, appLifecycleProvider,
            )
    }).build()

    private fun crawls(outcome: SearchCrawler.Outcome) {
        coEvery { crawler.crawl(any(), any(), any(), any(), any(), any(), any()) } returns outcome
    }

    @Test
    fun doesNothingWhenSearchIsOff() = runTest {
        enabled = false

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify(exactly = 0) { crawler.crawl(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun aFinishedCrawlDismissesTheNotification() = runTest {
        crawls(SearchCrawler.Outcome.FINISHED)

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify { notifier.dismiss(userId) }
        coVerify(exactly = 0) { manager.start(any(), any()) }
    }

    @Test
    fun anInterruptedCrawlAsksForAContinuation() = runTest {
        crawls(SearchCrawler.Outcome.INTERRUPTED)

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        coVerify { manager.start(userId, continuing = true) }
    }

    @Test
    fun aCrawlWaitingAfterFailuresIsRetried() = runTest {
        crawls(SearchCrawler.Outcome.RETRY_LATER)

        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
    }

    @Test
    fun theLastIndexingPassRunsWhateverTheOutcome() = runTest {
        crawls(SearchCrawler.Outcome.RETRY_LATER)

        worker().doWork()

        coVerify { indexer.indexPending(userId, "share") }
    }

    @Test
    fun theForegroundNotificationIsTheTransferOne() = runTest {
        val info = worker().getForegroundInfo()

        assertEquals(7, info.notificationId)
        assertTrue(info.notification === notification)
    }

    @Test
    fun aMissingMainShareIsRetriedThenGivenUp() = runTest {
        every { getMainShare(userId) } returns flowOf(DataResult.Error.Local("no share", null))

        assertEquals(ListenableWorker.Result.retry(), worker(attempt = 0).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker(attempt = SearchCrawlWorker.MAX_SHARE_ATTEMPTS).doWork())
    }
}
