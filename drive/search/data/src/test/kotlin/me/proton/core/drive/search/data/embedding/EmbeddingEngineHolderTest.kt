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

package me.proton.core.drive.search.data.embedding

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import me.proton.core.drive.search.data.model.DeviceProfile
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend.CPU
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EmbeddingEngineHolderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val catalog = EmbeddingModelCatalog(DeviceProfile("", "", 30, listOf("x86_64"), 8_000_000_000))
    private val factory = FakeTextEmbedderFactory()
    private val preferences = SmartSearchPreferences(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("test", 0),
        appVersion = 1,
    )
    private val store by lazy {
        val directory = folder.newFolder("models")
        // The store checks the size: a sparse file of the right one stands in for the model
        ModelStore(directory).also { store ->
            val model = catalog.file(CPU)
            java.io.RandomAccessFile(store.partFile(model), "rw").use { it.setLength(model.sizeBytes) }
            store.install(model)
        }
    }

    @Before
    fun setUp() {
        preferences.verifiedBackend = CPU
    }

    private fun TestScope.holder() = EmbeddingEngineHolder(
        factory, catalog, store, preferences, backgroundScope, UnconfinedTestDispatcher(testScheduler),
    )

    @Test
    fun `the model is loaded once while in use and closed when idle`() = runTest {
        val holder = holder()

        holder.use { _, _ -> }
        holder.use { _, _ -> }
        assertEquals(1, factory.loaded.size)
        assertEquals(0, factory.closed)

        advanceTimeBy(2.minutes)
        assertEquals(1, factory.closed)

        holder.use { _, _ -> }
        assertEquals(2, factory.loaded.size)
    }

    @Test
    fun `the space of the vectors comes with the model`() = runTest {
        assertEquals(catalog.vectorSpace(CPU), holder().use { _, space -> space })
    }

    @Test
    fun `without a model that loads there is nothing to use`() = runTest {
        factory.broken += CPU

        assertEquals(null, holder().use { _, _ -> "used" })
        assertEquals(null, preferences.verifiedBackend)
    }
}
