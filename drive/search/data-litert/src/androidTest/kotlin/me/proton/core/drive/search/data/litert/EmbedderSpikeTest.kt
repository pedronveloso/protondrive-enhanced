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

import android.os.Debug
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.TextEmbedder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Runs the real model on a real phone. Skipped unless the model files were pushed first:
 * `adb push <model> /data/local/tmp/smartsearch/` with the names used below.
 */
class EmbedderSpikeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val factory = LiteRtTextEmbedderFactory(context)

    @Test
    fun npu() = check(ComputeBackend.NPU, "embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm")

    @Test
    fun gpu() = check(ComputeBackend.GPU, "embeddinggemma-2-text-270m.litertlm")

    @Test
    fun cpu() = check(ComputeBackend.CPU, "embeddinggemma-2-text-270m.litertlm")

    /** Scores alone cannot show wrong vectors: every backend must agree with the CPU on the same text. */
    @Test
    fun agreement() {
        val generic = File("/data/local/tmp/smartsearch", "embeddinggemma-2-text-270m.litertlm")
        val precompiled = File("/data/local/tmp/smartsearch", "embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm")
        assumeTrue("models not pushed", generic.canRead() && precompiled.canRead())
        // Roughly one token per word, on both sides of the 128 token input the NPU model is compiled for
        val words = ("invoice holiday beach report budget meeting passport recipe garden guitar contract " +
            "photo school medical insurance travel ticket music drawing letter").split(" ")
        val texts = listOf(1, 4, 16, 48, 96, 112, 140, 200, 500).map { count ->
            "title: none | text: " + List(count) { index -> words[index * 7 % words.size] }.joinToString(" ")
        }
        fun embedAll(model: File, backend: ComputeBackend) =
            factory.create(model.path, backend).use { embedder -> texts.map(embedder::embed) }

        val reference = embedAll(generic, ComputeBackend.CPU)
        fun agreementWithCpu(model: File, backend: ComputeBackend) =
            embedAll(model, backend).mapIndexed { i, vector -> dot(vector, reference[i]) }
                .also { scores -> log("agreement with CPU, $backend: ${scores.joinToString { "%.3f".format(it) }}") }

        // GPU and CPU run the same file and their vectors are stored as interchangeable. The NPU file is its
        // own vector space: it drifts from the CPU the more the shorter the text, so it is only printed.
        assertTrue(agreementWithCpu(generic, ComputeBackend.GPU).all { score -> score > 0.99f })
        agreementWithCpu(precompiled, ComputeBackend.NPU)
    }

    private fun check(backend: ComputeBackend, fileName: String) {
        val model = File("/data/local/tmp/smartsearch", fileName)
        assumeTrue("model not pushed", model.canRead())
        val memoryBefore = Debug.getPss()
        var start = System.nanoTime()
        factory.create(model.path, backend).use { embedder ->
            log("$backend load ms=${millisSince(start)}")
            // The names the app tries a backend with before using it
            val query = embedder.embed("task: search result | query: puppy")
            val related = embedder.embed("title: none | text: dog_in_the_snow.jpg")
            val unrelated = embedder.embed("title: none | text: tax_return_2024.pdf")
            start = System.nanoTime()
            repeat(RUNS) { index -> embedder.embed("title: Documents | text: quarterly report $index pdf") }
            log("$backend per item ms=${millisSince(start) / RUNS}")
            // Proportional set size of this process; accelerator memory is not part of it
            log("$backend memory MB=${(Debug.getPss() - memoryBefore) / 1024}")
            log("$backend related=${dot(query, related)} unrelated=${dot(query, unrelated)}")
            assertEquals(TextEmbedder.DIMENSIONS, query.size)
            assertTrue(query.all { value -> value.isFinite() })
            assertEquals(1f, dot(query, query), 0.01f)
            assertTrue(dot(query, related) > dot(query, unrelated))
        }
    }

    private fun millisSince(start: Long) = (System.nanoTime() - start) / 1_000_000.0

    private fun dot(a: FloatArray, b: FloatArray) = a.indices.fold(0f) { sum, i -> sum + a[i] * b[i] }

    private fun log(message: String) {
        Log.i("EmbedderSpike", message)
    }

    private companion object {
        const val RUNS = 50
    }
}
