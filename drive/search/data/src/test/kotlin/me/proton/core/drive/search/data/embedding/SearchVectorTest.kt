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

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

class SearchVectorTest {

    private fun unit(random: Random) = FloatArray(256) { random.nextFloat() - 0.5f }.let { vector ->
        val length = sqrt(vector.fold(0f) { sum, value -> sum + value * value })
        FloatArray(vector.size) { i -> vector[i] / length }
    }

    @Test
    fun `a stored vector keeps its similarities`() {
        val random = Random(1)
        repeat(100) {
            val query = unit(random)
            val name = unit(random)
            val exact = query.indices.fold(0f) { sum, i -> sum + query[i] * name[i] }

            assertEquals(exact, SearchVector.similarity(query, SearchVector.quantize(name)), 0.005f)
            assertEquals(1f, SearchVector.similarity(query, SearchVector.quantize(query)), 0.001f)
        }
    }

    @Test
    fun `an empty vector matches nothing`() {
        assertEquals(0f, SearchVector.similarity(floatArrayOf(1f, 0f), SearchVector.quantize(floatArrayOf(0f, 0f))))
    }
}
