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

package me.proton.core.drive.search.data.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.embedding.FakeTextEmbedderFactory
import me.proton.core.drive.search.data.model.DeviceProfile
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.EmbeddingModelFile
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend.CPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.GPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.NPU
import me.proton.core.drive.search.domain.entity.SmartSearchModelState.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ModelInstallerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val catalog = EmbeddingModelCatalog(
        DeviceProfile("QTI", "SM8750", 34, listOf("arm64-v8a"), 8_000_000_000)
    )
    private val factory = FakeTextEmbedderFactory()
    private val preferences = SmartSearchPreferences(context.getSharedPreferences("test", 0), appVersion = 1)
    private val store by lazy { ModelStore(folder.newFolder("models")) }

    private fun TestScope.installer(downloader: ResumableDownloader = downloads()) = ModelInstaller(
        catalog = catalog,
        preferences = preferences,
        store = store,
        downloader = downloader,
        engine = EmbeddingEngineHolder(
            factory, catalog, store, preferences, backgroundScope, UnconfinedTestDispatcher(testScheduler),
        ),
    )

    /** Downloads that always work, leaving an empty file of the right name */
    private fun downloads(): ResumableDownloader = mockk {
        coEvery { download(any(), any()) } answers {
            store.file(firstArg<EmbeddingModelFile>()).apply { parentFile?.mkdirs() }.writeText("model")
            DownloadResult.Completed
        }
    }

    @Test
    fun `the best backend is kept when it works`() = runTest {
        assertEquals(ModelInstaller.Result.Ready(NPU), installer().install {})

        assertEquals(NPU, preferences.verifiedBackend)
        assertEquals(listOf(NPU), factory.loaded)
    }

    @Test
    fun `a broken NPU falls back to the GPU and its file is removed`() = runTest {
        factory.broken += NPU

        assertEquals(ModelInstaller.Result.Ready(GPU), installer().install {})

        assertTrue(preferences.hasFailed(NPU))
        assertFalse(store.file(catalog.file(NPU)).exists())
        assertTrue(store.file(catalog.file(GPU)).exists())
    }

    @Test
    fun `wrong answers count as a failure`() = runTest {
        factory.wrong += listOf(NPU, GPU)

        assertEquals(ModelInstaller.Result.Ready(CPU), installer().install {})

        assertTrue(preferences.hasFailed(GPU))
    }

    @Test
    fun `nothing that works is unsupported`() = runTest {
        factory.broken += listOf(NPU, GPU, CPU)

        assertEquals(ModelInstaller.Result.Failed(Reason.UNSUPPORTED, retryable = false), installer().install {})

        assertEquals(null, preferences.verifiedBackend)
    }

    @Test
    fun `a backend that failed before is not downloaded for again`() = runTest {
        preferences.markFailed(NPU)
        val downloader = downloads()

        installer(downloader).install {}

        coVerify(exactly = 0) { downloader.download(catalog.file(NPU), any()) }
    }

    @Test
    fun `a failed download stops there, to be resumed for the same backend`() = runTest {
        val downloader = mockk<ResumableDownloader> {
            coEvery { download(any(), any()) } returns DownloadResult.Failed(Reason.DOWNLOAD, retryable = true)
        }

        val result = installer(downloader).install {}

        assertEquals(ModelInstaller.Result.Failed(Reason.DOWNLOAD, retryable = true), result)
        assertFalse(preferences.hasFailed(NPU))
    }
}
