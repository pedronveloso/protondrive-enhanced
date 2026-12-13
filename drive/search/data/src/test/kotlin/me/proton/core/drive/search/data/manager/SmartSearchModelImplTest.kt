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
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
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

    private fun model(wifiOnly: Boolean = false) = SmartSearchModelImpl(
        appContext = context,
        catalog = EmbeddingModelCatalog(DeviceProfile("QTI", "SM8750", 34, listOf("arm64-v8a"), 8_000_000_000)),
        preferences = preferences,
        store = store,
        engine = engine,
        factory = mockk(relaxed = true),
        settings = mockk<SearchSettings> { every { this@mockk.wifiOnly(any()) } returns flowOf(wifiOnly) },
    )

    private fun work(): WorkInfo = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(SmartSearchModelImpl.UNIQUE_NAME).get()
        .single()

    @Test
    fun `installing queues one download, on Wi-Fi only when asked`() = runTest {
        val model = model(wifiOnly = true)

        model.install(alice)

        assertEquals(NetworkType.UNMETERED, work().constraints.requiredNetworkType)
        assertEquals(setOf("alice"), preferences.users)
        assertEquals(SmartSearchModelState.Waiting, model.state.first())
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
