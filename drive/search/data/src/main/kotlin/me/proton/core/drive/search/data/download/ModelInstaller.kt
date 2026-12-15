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

import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.entity.SmartSearchModelState.Reason
import javax.inject.Inject

/**
 * Brings the model to a working state: fetches the file for the best backend, tries it, and goes on to the next
 * backend when it does not work on this phone.
 */
class ModelInstaller @Inject constructor(
    private val catalog: EmbeddingModelCatalog,
    private val preferences: SmartSearchPreferences,
    private val store: ModelStore,
    private val downloader: ResumableDownloader,
    private val engine: EmbeddingEngineHolder,
) {
    sealed interface Result {
        data class Ready(val backend: ComputeBackend) : Result

        data class Failed(val reason: Reason, val retryable: Boolean) : Result
    }

    suspend fun install(onState: suspend (SmartSearchModelState) -> Unit): Result {
        catalog.supportedBackends.forEach { backend ->
            if (preferences.hasFailed(backend)) return@forEach
            val file = catalog.file(backend)
            val download = downloader.download(file) { bytes ->
                onState(SmartSearchModelState.Downloading(bytes, file.sizeBytes))
            }
            if (download is DownloadResult.Failed) return Result.Failed(download.reason, download.retryable)
            onState(SmartSearchModelState.Checking)
            if (engine.verify(backend)) {
                preferences.verifiedBackend = backend
                store.deleteAllExcept(file)
                return Result.Ready(backend)
            }
            // Only the NPU has a file of its own, of no use once the NPU is given up on
            if (backend == ComputeBackend.NPU) store.delete(file)
        }
        return Result.Failed(Reason.UNSUPPORTED, retryable = false)
    }
}
