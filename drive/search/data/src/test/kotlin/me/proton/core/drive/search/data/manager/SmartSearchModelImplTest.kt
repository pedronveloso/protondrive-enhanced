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

package me.proton.core.drive.search.data.manager

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.model.DeviceProfile
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.usecase.SearchSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartSearchModelImplTest {

    private val alice = UserId("alice")
    private val bob = UserId("bob")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = SmartSearchPreferences(context.getSharedPreferences("test", 0), appVersion = 1)
    private val engine = mockk<EmbeddingEngineHolder>(relaxed = true) { every { readyBackend() } returns null }
    private val store = mockk<ModelStore>(relaxed = true)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
    }

    private val wifiOnly = MutableStateFlow(false)
    private val catalog = EmbeddingModelCatalog(DeviceProfile("QTI", "SM8750", 34, listOf("arm64-v8a"), 8_000_000_000))

    private fun model(catalog: EmbeddingModelCatalog = this.catalog) = SmartSearchModelImpl(
        appContext = context,
        catalog = catalog,
        preferences = preferences,
        store = store,
        engine = engine,
        factory = mockk(relaxed = true),
        settings = mockk<SearchSettings> { every { this@mockk.wifiOnly(any()) } returns wifiOnly },
    )

    private fun works(): List<WorkInfo> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(SmartSearchModelImpl.UNIQUE_NAME).get()

    private fun work(): WorkInfo = works().single()

    @Test
    fun `installing queues one download, on Wi-Fi only when asked`() = runTest {
        wifiOnly.value = true
        val model = model()

        model.install(alice)

        assertEquals(NetworkType.UNMETERED, work().constraints.requiredNetworkType)
        assertEquals(setOf("alice"), preferences.users)
        assertEquals(SmartSearchModelState.Waiting, model.state.first())
    }

    @Test
    fun `changing Wi-Fi preference replaces a queued download`() = runTest {
        val model = model()
        model.install(alice)
        val initial = work()

        wifiOnly.value = true
        model.updateDownloadConstraints(alice)

        val replacement = works().single { !it.state.isFinished }
        assertNotEquals(initial.id, replacement.id)
        assertEquals(NetworkType.UNMETERED, replacement.constraints.requiredNetworkType)
    }

    @Test
    fun `another account waits for last-account cleanup before installing`() = runTest {
        val model = model()
        model.install(alice)
        val releasing = CompletableDeferred<Unit>()
        val finishRelease = CompletableDeferred<Unit>()
        coEvery { engine.release() } coAnswers {
            releasing.complete(Unit)
            finishRelease.await()
        }

        withContext(Dispatchers.IO) {
            val release = async { model.release(alice) }
            releasing.await()
            val install = async(start = CoroutineStart.UNDISPATCHED) { model.ensureInstalled(bob) }

            try {
                assertFalse(install.isCompleted)
                assertEquals(emptySet<String>(), preferences.users)
            } finally {
                finishRelease.complete(Unit)
            }
            release.await()
            install.await()
        }

        assertEquals(setOf(bob.id), preferences.users)
        assertEquals(WorkInfo.State.ENQUEUED, works().single { !it.state.isFinished }.state)
    }

    @Test
    fun `the estimate includes the NPU file and one shared GPU and CPU file`() = runTest {
        assertEquals(
            catalog.file(ComputeBackend.NPU).sizeBytes + catalog.file(ComputeBackend.GPU).sizeBytes,
            model().estimatedDownloadSizeBytes(),
        )
    }

    @Test
    fun `the estimate counts the GPU and CPU file once without an NPU`() = runTest {
        val generic = EmbeddingModelCatalog(DeviceProfile("", "", 34, listOf("arm64-v8a"), 8_000_000_000))
        assertEquals(generic.file(ComputeBackend.GPU).sizeBytes, model(generic).estimatedDownloadSizeBytes())
    }

    @Test
    fun `the model stays while another account uses it`() = runTest {
        val model = model()
        model.install(alice)
        model.install(bob)

        model.release(alice)

        assertEquals(WorkInfo.State.ENQUEUED, work().state)
        coVerify(exactly = 0) { engine.release() }
    }

    @Test
    fun `the last account releasing it cancels the download and deletes the files`() = runTest {
        val model = model()
        model.install(alice)

        model.release(alice)

        assertEquals(WorkInfo.State.CANCELLED, work().state)
        coVerify { engine.release() }
        coVerify { store.deleteAll() }
        assertEquals(SmartSearchModelState.NotInstalled, model.state.first())
    }

    @Test
    fun `an installed model is ready and is not downloaded again`() = runTest {
        every { engine.readyBackend() } returns ComputeBackend.NPU
        val model = model()

        model.ensureInstalled(alice)

        assertEquals(0L, model.estimatedDownloadSizeBytes())
        assertEquals(
            emptyList<WorkInfo>(),
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(SmartSearchModelImpl.UNIQUE_NAME).get(),
        )
        assertEquals(
            SmartSearchModelState.Ready(ComputeBackend.NPU),
            model.state.first(),
        )
    }
}
