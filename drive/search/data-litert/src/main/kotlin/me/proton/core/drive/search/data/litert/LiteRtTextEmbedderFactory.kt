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

package me.proton.core.drive.search.data.litert

import android.content.Context
import android.system.Os
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import dagger.hilt.android.qualifiers.ApplicationContext
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.TextEmbedder
import me.proton.core.drive.search.domain.embedding.TextEmbedderFactory
import java.io.File
import javax.inject.Inject

/** EmbeddingGemma through LiteRT-LM, which runs entirely on the device and reports nothing to anyone. */
class LiteRtTextEmbedderFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) : TextEmbedderFactory {

    override fun create(modelPath: String, backend: ComputeBackend): TextEmbedder {
        val engine = EmbeddingEngine(
            EmbeddingEngineConfig(
                modelPath = modelPath,
                backend = backend.toLiteRt(),
                cacheDir = File(cacheRoot(), backend.name.lowercase()).apply { mkdirs() }.path,
            )
        )
        runCatching { engine.initialize() }
            .onFailure { runCatching { engine.close() } }
            .getOrThrow()
        return LiteRtTextEmbedder(engine)
    }

    override fun clearCache() {
        cacheRoot().deleteRecursively()
    }

    private fun cacheRoot() = File(context.cacheDir, "litert")

    private fun ComputeBackend.toLiteRt(): Backend = when (this) {
        ComputeBackend.NPU -> {
            val libraries = context.applicationInfo.nativeLibraryDir
            // The Hexagon DSP looks for its half of the runtime on this path
            Os.setenv("ADSP_LIBRARY_PATH", libraries, true)
            Backend.NPU(nativeLibraryDir = libraries)
        }
        ComputeBackend.GPU -> Backend.GPU()
        ComputeBackend.CPU -> Backend.CPU()
    }

    private class LiteRtTextEmbedder(private val engine: EmbeddingEngine) : TextEmbedder {
        override fun embed(text: String): FloatArray = engine.computeEmbedding(
            listOf(InputData.Text(text)),
            EmbeddingOptions(normalize = true, outputSize = TextEmbedder.DIMENSIONS),
        ).embedding

        override fun close() = engine.close()
    }
}
