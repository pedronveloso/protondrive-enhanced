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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.proton.core.drive.search.data.model.EmbeddingModelFile
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.domain.entity.SmartSearchModelState.Reason
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** How a download attempt ended. [Failed.retryable] ones are worth trying again later. */
sealed interface DownloadResult {
    data object Completed : DownloadResult

    data class Failed(val reason: Reason, val retryable: Boolean) : DownloadResult
}

/**
 * Downloads a model file into [ModelStore], resuming a partial one with a Range request, then checks its size and
 * SHA-256 before putting it in place. The sources are pinned to a commit, so a mismatch means corruption and the
 * partial file is thrown away.
 *
 * Cancelling the calling coroutine stops the transfer and keeps the partial file for next time.
 */
class ResumableDownloader(
    private val client: OkHttpClient,
    private val store: ModelStore,
) {
    /**
     * The client is a plain one of its own, never Proton's API client: the model host is a third party and must
     * not be sent anything about the account.
     */
    @Inject
    constructor(store: ModelStore) : this(
        client = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build(),
        store = store,
    )

    /** [onProgress] is told how many bytes of the file are on disk, a few times a second. */
    suspend fun download(
        model: EmbeddingModelFile,
        onProgress: suspend (Long) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        if (store.isInstalled(model)) return@withContext DownloadResult.Completed
        val part = store.partFile(model)
        part.parentFile?.mkdirs()
        var existing = part.length()
        if (existing > model.sizeBytes) {
            part.delete()
            existing = 0
        }
        if (existing < model.sizeBytes) {
            val needed = model.sizeBytes - existing
            if (store.freeBytes() < needed + needed / SPACE_MARGIN_DIVISOR) {
                return@withContext DownloadResult.Failed(Reason.STORAGE, retryable = false)
            }
            val fetched = try {
                fetch(model, part, existing, onProgress)
            } catch (e: IOException) {
                NETWORK_FAILURE
            }
            if (fetched != DownloadResult.Completed) return@withContext fetched
        }
        when {
            !sha256(part).equals(model.sha256, ignoreCase = true) -> {
                part.delete()
                DownloadResult.Failed(Reason.DOWNLOAD, retryable = false)
            }
            !store.install(model) -> DownloadResult.Failed(Reason.STORAGE, retryable = false)
            else -> DownloadResult.Completed
        }
    }

    private suspend fun fetch(
        model: EmbeddingModelFile,
        part: File,
        startAt: Long,
        onProgress: suspend (Long) -> Unit,
    ): DownloadResult {
        var offset = startAt
        repeat(ATTEMPTS) {
            val request = Request.Builder()
                .url(model.url)
                .apply { if (offset > 0) header("Range", "bytes=$offset-") }
                .build()
            client.newCall(request).execute().use { response ->
                val code = response.code
                when {
                    // A fresh download, or a server that ignored the range: take the whole body
                    code == HTTP_OK -> return copy(response, part, 0, model, onProgress)
                    code == HTTP_PARTIAL && offset > 0 && response.startsAt() == offset ->
                        return copy(response, part, offset, model, onProgress)
                    code == HTTP_PARTIAL || code == HTTP_RANGE_NOT_SATISFIABLE -> {
                        // What is on disk does not line up with the server's copy: start over
                        part.delete()
                        offset = 0
                    }
                    code >= HTTP_SERVER_ERROR || code == HTTP_TOO_MANY_REQUESTS -> return NETWORK_FAILURE
                    else -> return DownloadResult.Failed(Reason.DOWNLOAD, retryable = false)
                }
            }
        }
        return DownloadResult.Failed(Reason.DOWNLOAD, retryable = false)
    }

    private fun Response.startsAt(): Long? =
        header("Content-Range")?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()

    private suspend fun copy(
        response: Response,
        part: File,
        startAt: Long,
        model: EmbeddingModelFile,
        onProgress: suspend (Long) -> Unit,
    ): DownloadResult {
        var written = startAt
        var lastReport = 0L
        RandomAccessFile(part, "rw").use { out ->
            if (startAt > 0) out.seek(startAt) else out.setLength(0)
            val buffer = ByteArray(BUFFER_BYTES)
            checkNotNull(response.body).source().use { source ->
                while (written <= model.sizeBytes) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    written += read
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= REPORT_INTERVAL_MS) {
                        lastReport = now
                        onProgress(written)
                    }
                }
            }
        }
        onProgress(written)
        return when {
            written == model.sizeBytes -> DownloadResult.Completed
            // The connection ended early: keep what arrived and resume later
            written < model.sizeBytes -> NETWORK_FAILURE
            else -> {
                part.delete()
                DownloadResult.Failed(Reason.DOWNLOAD, retryable = false)
            }
        }
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private companion object {
        val NETWORK_FAILURE = DownloadResult.Failed(Reason.DOWNLOAD, retryable = true)
        const val ATTEMPTS = 2
        const val BUFFER_BYTES = 64 * 1024
        const val TIMEOUT_SECONDS = 60L
        const val REPORT_INTERVAL_MS = 500L
        const val SPACE_MARGIN_DIVISOR = 10L
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_SERVER_ERROR = 500
    }
}
