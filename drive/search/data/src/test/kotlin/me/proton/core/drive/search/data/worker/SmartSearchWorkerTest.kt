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
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.extension.asSuccess
import me.proton.core.drive.search.data.download.ModelInstaller
import me.proton.core.drive.search.data.embedding.SearchEmbeddingIndexer
import me.proton.core.drive.search.data.manager.SmartSearchIndexImpl
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.share.domain.entity.Share
import me.proton.core.drive.share.domain.entity.ShareId
import me.proton.core.drive.share.domain.usecase.GetMainShare
import me.proton.core.presentation.app.AppLifecycleProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartSearchWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val userId = UserId("user")
    private val shareId = ShareId(userId, "main")
    private val lifecycle = mockk<AppLifecycleProvider> {
        every { state } returns MutableStateFlow(AppLifecycleProvider.State.Background)
    }

    @Test
    fun `a successful installation requests indexing`() = runTest {
        val installer = mockk<ModelInstaller> {
            coEvery { install(any()) } returns ModelInstaller.Result.Ready(ComputeBackend.GPU)
        }
        val index = mockk<SmartSearchIndex>(relaxed = true)
        val worker = TestListenableWorkerBuilder<SmartSearchModelWorker>(
            context,
            inputData = workDataOf(SmartSearchModelWorker.KEY_USER_ID to userId.id),
        ).setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                SmartSearchModelWorker(appContext, workerParameters, installer, index, mockk(), lifecycle)
        }).build()

        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        coVerify(exactly = 1) { index.update(userId) }
    }

    @Test
    fun `an interrupted embedding run queues a continuation`() = runTest {
        val share = mockk<Share> { every { id } returns shareId }
        val mainShare = mockk<GetMainShare> { every { this@mockk(userId) } returns flowOf(share.asSuccess) }
        val indexer = mockk<SearchEmbeddingIndexer> {
            coEvery { embedPending(userId, shareId.id, any()) } returns SearchEmbeddingIndexer.Outcome.INTERRUPTED
        }
        val index = mockk<SmartSearchIndexImpl>(relaxed = true)
        val settings = mockk<SearchSettings> {
            every { enabled(userId) } returns flowOf(true)
            every { smartSearchEnabled(userId) } returns flowOf(true)
        }
        val worker = TestListenableWorkerBuilder<SearchEmbeddingWorker>(
            context,
            inputData = workDataOf(SearchEmbeddingWorker.KEY_USER_ID to userId.id),
        ).setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                SearchEmbeddingWorker(appContext, workerParameters, mainShare, indexer, settings, index, mockk(), lifecycle)
        }).build()

        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        verify(exactly = 1) { index.enqueue(userId, continuing = true) }
    }
}
