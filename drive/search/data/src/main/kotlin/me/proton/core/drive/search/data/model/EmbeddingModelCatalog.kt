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

package me.proton.core.drive.search.data.model

import android.os.Build
import me.proton.core.drive.search.data.embedding.EmbeddingText
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import javax.inject.Inject

/**
 * EmbeddingGemma-2, text only (Apache 2.0), and which of its files this phone uses. The NPU needs a file compiled
 * for the chip; the GPU and CPU share a generic one.
 */
class EmbeddingModelCatalog @Inject constructor(private val device: DeviceProfile) {

    private val npuChip: String? = device.socModel
        // Variants are written SM8750-AC and the like: the number before the dash picks the chip
        .uppercase().takeWhile { char -> char.isLetterOrDigit() }
        .let { model -> QUALCOMM_FILES.keys.firstOrNull { chip -> model.startsWith(chip) } }
        .takeIf {
            device.sdkInt >= Build.VERSION_CODES.S &&
                device.socManufacturer.equals(QUALCOMM, ignoreCase = true) &&
                ARM64 in device.abis
        }

    /** Best first. Empty when smart search is not offered on this phone. */
    val supportedBackends: List<ComputeBackend> = when {
        device.totalMemoryBytes < MIN_MEMORY_BYTES -> emptyList()
        ARM64 in device.abis -> listOfNotNull(
            ComputeBackend.NPU.takeIf { npuChip != null },
            ComputeBackend.GPU,
            ComputeBackend.CPU,
        )
        // Emulators
        X86_64 in device.abis -> listOf(ComputeBackend.CPU)
        else -> emptyList()
    }

    fun file(backend: ComputeBackend): EmbeddingModelFile = when (backend) {
        ComputeBackend.NPU -> QUALCOMM_FILES.getValue(checkNotNull(npuChip) { "No NPU model for this chip" })
        ComputeBackend.GPU, ComputeBackend.CPU -> GENERIC_FILE
    }

    /**
     * Names what made a vector. Only vectors of one space can be compared: the NPU files answer differently
     * from the generic one, which gives the same vectors on the GPU and the CPU.
     */
    fun vectorSpace(backend: ComputeBackend): String {
        val hardware = if (backend == ComputeBackend.NPU) "npu-$npuChip" else GENERIC
        return "${REVISION.take(SHORT_REVISION)}-${EmbeddingText.FORMAT}-$hardware"
    }

    /**
     * From the similarity below which a name is unrelated to the one that is as close as it gets, measured
     * on file names for each family of vectors.
     */
    fun similarityRange(space: String): ClosedFloatingPointRange<Float> =
        if (space.endsWith(GENERIC)) GENERIC_SIMILARITY else NPU_SIMILARITY

    private companion object {
        val GENERIC_SIMILARITY = 0.73f..0.84f
        val NPU_SIMILARITY = 0.39f..0.62f
        const val GENERIC = "generic"
        const val QUALCOMM = "QTI"
        const val ARM64 = "arm64-v8a"
        const val X86_64 = "x86_64"

        /** A 4 GB phone reports a little less than that; the model takes about 0.5 GB when loaded */
        const val MIN_MEMORY_BYTES = 3_500_000_000L

        const val REVISION = "9be6e8b90982095dc05c2bd162e4b954ee4dbac7"
        const val SHORT_REVISION = 8

        fun file(name: String, sizeBytes: Long, sha256: String) = EmbeddingModelFile(
            name = name,
            url = "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/$REVISION/$name",
            sizeBytes = sizeBytes,
            sha256 = sha256,
        )

        val GENERIC_FILE = file(
            "embeddinggemma-2-text-270m.litertlm",
            164_626_432,
            "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
        )

        val QUALCOMM_FILES = mapOf(
            "SM8550" to file(
                "embeddinggemma-2-text-270m_Qualcomm_SM8550.litertlm",
                207_896_576,
                "6a5043146940e738cfa9111aa445b1cdb3dc7bbef30caef367622f14ada1a895",
            ),
            "SM8650" to file(
                "embeddinggemma-2-text-270m_Qualcomm_SM8650.litertlm",
                207_798_272,
                "7dabcb17eed982d6de4435aaf29cc56147a627f6ab20a1e37aadd7af5399457b",
            ),
            "SM8750" to file(
                "embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm",
                187_596_800,
                "b5615709768db4ca4fb4f04514e7e41b0680ccb12dd5f90371193f7fd12e7c99",
            ),
            "SM8850" to file(
                "embeddinggemma-2-text-270m_Qualcomm_SM8850.litertlm",
                202_293_248,
                "72992b649c812ae9e30ffa9ad88fc662e649f7b643500d28051fbd457ad0d22a",
            ),
        )
    }
}
