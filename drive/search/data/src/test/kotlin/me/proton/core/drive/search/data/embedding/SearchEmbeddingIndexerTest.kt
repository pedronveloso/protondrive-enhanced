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
import io.mockk.every
import io.mockk.mockk
import java.io.RandomAccessFile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.arch.DataResult
import me.proton.core.drive.base.domain.extension.asSuccess
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.folder
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.standardShareByMe
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.index.FakeSearchKeyWrapper
import me.proton.core.drive.search.data.index.FakeSearchNameDecryptor
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.data.manager.SmartSearchIndexImpl
import me.proton.core.drive.search.data.model.DeviceProfile
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.ComputeBackend.GPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.NPU
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.entity.SmartSearchProgress
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import me.proton.core.drive.share.domain.entity.Share
import me.proton.core.drive.share.domain.usecase.GetMainShare
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SearchEmbeddingIndexerTest {
    @get:Rule
    val database = DriveDatabaseRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val db get() = database.db
    private val shareId = mainShareId.id
    private val keyProvider by lazy { SearchKeyProvider(db, FakeSearchKeyWrapper()) }
    private val cipher = SearchNameCipher()
    private val names by lazy { SearchIndexer(db, keyProvider, cipher, FakeSearchNameDecryptor()) }
    private val factory = FakeTextEmbedderFactory()
    private val catalog = EmbeddingModelCatalog(
        DeviceProfile("QTI", "SM8750", 34, listOf("arm64-v8a"), 8_000_000_000)
    )
    private val preferences = SmartSearchPreferences(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("test", 0),
        appVersion = 1,
    )
    private val store by lazy {
        ModelStore(folder.newFolder("models"))
    }

    @Before
    fun setUp() = runTest {
        database.myFiles {}
        install(NPU)
    }

    private fun install(backend: ComputeBackend) {
        val model = catalog.file(backend)
        // The store checks the size: a sparse file of the right one stands in for the model
        store.partFile(model).apply { parentFile?.mkdirs() }
        RandomAccessFile(store.partFile(model), "rw").use { it.setLength(model.sizeBytes) }
        store.install(model)
        preferences.verifiedBackend = backend
    }

    private fun TestScope.indexer() = SearchEmbeddingIndexer(
        db = db,
        keyProvider = keyProvider,
        cipher = cipher,
        engine = EmbeddingEngineHolder(
            factory, catalog, store, preferences, backgroundScope, UnconfinedTestDispatcher(testScheduler),
        ),
        catalog = catalog,
    )

    private suspend fun link(
        id: String,
        name: String,
        shareId: String = this.shareId,
        parentId: String = "root-id",
    ) {
        db.driveLinkDao.insertOrUpdate(
            NullableLinkEntity(
                userId = userId,
                shareId = shareId,
                id = id,
                parentId = parentId,
                type = 2L,
                signatureAddress = "",
                name = "enc:$name",
            )
        )
        names.indexPending(userId, shareId)
    }

    private suspend fun vectors(backend: ComputeBackend = NPU) =
        db.searchEmbeddingDao.getVectors(userId, shareId, catalog.vectorSpace(backend))

    private suspend fun progress(backend: ComputeBackend = NPU) =
        db.searchEmbeddingDao.observeCounts(userId, shareId, catalog.vectorSpace(backend)).first()
            .let { counts -> counts.ready to counts.total }

    @Test
    fun `every indexed name gets a vector once`() = runTest {
        link("a", "bill.pdf")
        link("b", "photo.jpg")
        val indexer = indexer()
        assertEquals(0L to 2L, progress())

        assertEquals(SearchEmbeddingIndexer.Outcome.FINISHED, indexer.embedPending(userId, shareId) { true })

        assertEquals(setOf("a", "b"), vectors().map { it.linkId }.toSet())
        assertEquals(2L to 2L, progress())
        assertEquals(emptyList<Any>(), db.searchEmbeddingDao.getPending(userId, shareId, catalog.vectorSpace(NPU), "", 10))
    }

    @Test
    fun `progress reports the main share when it becomes available`() = runTest {
        val otherShare = database.standardShareByMe("other") {
            folder(id = share.linkId) {}
        }
        link("a", "bill.pdf")
        link("b", "photo.jpg")
        link("a", "shared.pdf", shareId = otherShare.id, parentId = "root-id-${otherShare.id}")
        val indexer = indexer()
        indexer.embedPending(userId, otherShare.id) { true }
        val share = mockk<Share> { every { id } returns mainShareId }
        val mainShare = MutableStateFlow<DataResult<Share>>(DataResult.Error.Local("Unavailable", null))
        val progress = SmartSearchIndexImpl(
            appContext = ApplicationProvider.getApplicationContext(),
            db = db,
            settings = mockk(),
            engine = mockk { every { readyBackend() } returns NPU },
            catalog = catalog,
            model = mockk<SmartSearchModel> { every { state } returns flowOf(SmartSearchModelState.Ready(NPU)) },
            getMainShare = mockk<GetMainShare> { every { this@mockk(userId) } returns mainShare },
        ).progress(userId)

        val counts = async { progress.take(2).toList() }
        runCurrent()
        mainShare.value = share.asSuccess

        assertEquals(listOf(SmartSearchProgress(0, 0), SmartSearchProgress(0, 2)), counts.await())
    }

    @Test
    fun `the vector is stored encrypted`() = runTest {
        link("a", "bill.pdf")

        indexer().embedPending(userId, shareId) { true }

        val blob = vectors().single().vectorBlob
        val plain = cipher.decryptBytes(
            keyProvider.getOrCreate(userId),
            SearchEmbeddingIndexer.vectorData(SearchNameCipher.associatedData(userId.id, shareId, "a")),
            blob,
        )
        assertEquals(256, plain.size)
    }

    @Test
    fun `a renamed link gets a new vector`() = runTest {
        link("a", "bill.pdf")
        val indexer = indexer()
        indexer.embedPending(userId, shareId) { true }
        val before = vectors().single().fingerprint

        link("a", "invoice.pdf")
        assertEquals(emptyList<Any>(), vectors())
        indexer.embedPending(userId, shareId) { true }

        assertEquals(false, before == vectors().single().fingerprint)
    }

    @Test
    fun `a model on other hardware makes its own vectors`() = runTest {
        link("a", "bill.pdf")
        val indexer = indexer()
        indexer.embedPending(userId, shareId) { true }

        install(GPU)
        assertEquals(0L to 1L, progress(GPU))
        indexer.embedPending(userId, shareId) { true }

        assertEquals(1, vectors(GPU).size)
        assertEquals(emptyList<Any>(), vectors(NPU))
    }

    @Test
    fun `an interrupted run keeps what it did`() = runTest {
        link("a", "bill.pdf")
        link("b", "photo.jpg")
        var allowed = 1

        val outcome = indexer().embedPending(userId, shareId) { allowed-- > 0 }

        assertEquals(SearchEmbeddingIndexer.Outcome.INTERRUPTED, outcome)
        assertEquals(1L to 2L, progress())
    }

    @Test
    fun `without a model that loads nothing is stored`() = runTest {
        link("a", "bill.pdf")
        factory.broken += NPU

        (1..SearchEmbeddingIndexer.MAX_FAILURES).forEach { i -> link("link-$i", "file-$i.pdf") }

        assertEquals(SearchEmbeddingIndexer.Outcome.FAILED, indexer().embedPending(userId, shareId) { true })

        assertEquals(emptyList<Any>(), vectors())
    }

    @Test
    fun `the vectors go with the search data`() = runTest {
        link("a", "bill.pdf")
        indexer().embedPending(userId, shareId) { true }

        db.searchEmbeddingDao.deleteAll(userId)

        assertEquals(false, db.searchEmbeddingDao.hasAny(userId))
    }
}
