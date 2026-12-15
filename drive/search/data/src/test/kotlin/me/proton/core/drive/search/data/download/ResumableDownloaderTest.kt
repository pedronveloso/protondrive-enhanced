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

import kotlinx.coroutines.test.runTest
import me.proton.core.drive.search.data.model.EmbeddingModelFile
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.domain.entity.SmartSearchModelState.Reason
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class ResumableDownloaderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val content = ByteArray(200_000) { index -> (index % 251).toByte() }
    private var freeSpace = Long.MAX_VALUE
    private lateinit var store: ModelStore
    private lateinit var downloader: ResumableDownloader

    @Before
    fun setUp() {
        server.start()
        store = ModelStore(folder.newFolder("models"), usableSpace = { freeSpace })
        downloader = ResumableDownloader(OkHttpClient(), store)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun model(sha256: String = sha256(content)) = EmbeddingModelFile(
        name = "model.litertlm",
        url = server.url("/model.litertlm").toString(),
        sizeBytes = content.size.toLong(),
        sha256 = sha256,
    )

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    private fun body(from: Int = 0, to: Int = content.size) = Buffer().write(content, from, to - from)

    private suspend fun download(model: EmbeddingModelFile = model()) = downloader.download(model) {}

    @Test
    fun `a fresh download is checked and installed`() = runTest {
        server.enqueue(MockResponse().setBody(body()))

        assertEquals(DownloadResult.Completed, download())

        assertTrue(store.isInstalled(model()))
        assertArrayEquals(content, store.file(model()).readBytes())
        assertFalse(store.partFile(model()).exists())
    }

    @Test
    fun `an installed file is not fetched again`() = runTest {
        server.enqueue(MockResponse().setBody(body()))
        download()

        assertEquals(DownloadResult.Completed, download())

        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a partial file is resumed from where it ends`() = runTest {
        store.partFile(model()).apply { parentFile?.mkdirs() }.writeBytes(content.copyOf(1_000))
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 1000-${content.size - 1}/${content.size}")
                .setBody(body(from = 1_000))
        )

        assertEquals(DownloadResult.Completed, download())

        assertEquals("bytes=1000-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(content, store.file(model()).readBytes())
    }

    @Test
    fun `a server that ignores the range replaces the partial file`() = runTest {
        store.partFile(model()).apply { parentFile?.mkdirs() }.writeBytes(ByteArray(1_000) { 7 })
        server.enqueue(MockResponse().setBody(body()))

        assertEquals(DownloadResult.Completed, download())

        assertArrayEquals(content, store.file(model()).readBytes())
    }

    @Test
    fun `a connection that ends early keeps the partial file for later`() = runTest {
        server.enqueue(MockResponse().setBody(body(to = 5_000)))

        assertEquals(DownloadResult.Failed(Reason.DOWNLOAD, retryable = true), download())

        assertEquals(5_000L, store.partFile(model()).length())
        assertFalse(store.isInstalled(model()))
    }

    @Test
    fun `a wrong checksum throws the file away`() = runTest {
        server.enqueue(MockResponse().setBody(body()))

        val result = download(model(sha256 = "00"))

        assertEquals(DownloadResult.Failed(Reason.DOWNLOAD, retryable = false), result)
        assertFalse(store.partFile(model()).exists())
        assertFalse(store.file(model()).exists())
    }

    @Test
    fun `server errors are retried later and a missing file is not`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(404))

        assertEquals(DownloadResult.Failed(Reason.DOWNLOAD, retryable = true), download())
        assertEquals(DownloadResult.Failed(Reason.DOWNLOAD, retryable = false), download())
    }

    @Test
    fun `nothing is fetched without room for it`() = runTest {
        freeSpace = content.size.toLong()

        assertEquals(DownloadResult.Failed(Reason.STORAGE, retryable = false), download())

        assertEquals(0, server.requestCount)
    }
}
