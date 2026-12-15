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

import me.proton.core.drive.search.domain.embedding.ComputeBackend.CPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.GPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.NPU
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EmbeddingModelCatalogTest {

    private fun catalog(
        manufacturer: String = "QTI",
        model: String = "SM8750",
        sdk: Int = 34,
        abis: List<String> = listOf("arm64-v8a"),
        memory: Long = 8_000_000_000,
    ) = EmbeddingModelCatalog(DeviceProfile(manufacturer, model, sdk, abis, memory))

    @Test
    fun `a listed Qualcomm chip is offered the NPU first, with its own file`() {
        val catalog = catalog()

        assertEquals(listOf(NPU, GPU, CPU), catalog.supportedBackends)
        assertEquals("embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm", catalog.file(NPU).name)
        assertEquals("embeddinggemma-2-text-270m.litertlm", catalog.file(GPU).name)
        assertEquals(catalog.file(GPU), catalog.file(CPU))
    }

    @Test
    fun `chip variants count as their base chip`() {
        assertEquals(listOf(NPU, GPU, CPU), catalog(model = "SM8650-AC").supportedBackends)
    }

    @Test
    fun `other chips, other makers and Android before 12 have no NPU`() {
        assertEquals(listOf(GPU, CPU), catalog(model = "SM7450").supportedBackends)
        assertEquals(listOf(GPU, CPU), catalog(manufacturer = "Google", model = "Tensor G5").supportedBackends)
        assertEquals(listOf(GPU, CPU), catalog(manufacturer = "", model = "", sdk = 30).supportedBackends)
    }

    @Test
    fun `an emulator runs on the CPU, and small or 32 bit phones are not offered smart search`() {
        assertEquals(listOf(CPU), catalog(abis = listOf("x86_64")).supportedBackends)
        assertEquals(emptyList<Any>(), catalog(memory = 3_000_000_000).supportedBackends)
        assertEquals(emptyList<Any>(), catalog(abis = listOf("armeabi-v7a")).supportedBackends)
    }

    @Test
    fun `GPU and CPU share a vector space and the NPU has its own`() {
        val catalog = catalog()

        assertEquals(catalog.vectorSpace(GPU), catalog.vectorSpace(CPU))
        assertNotEquals(catalog.vectorSpace(NPU), catalog.vectorSpace(CPU))
        assertNotEquals(catalog.vectorSpace(NPU), catalog(model = "SM8850").vectorSpace(NPU))
    }
}
