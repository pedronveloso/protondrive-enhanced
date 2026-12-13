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

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A vector as it is stored: one byte per dimension, which is a quarter of the floats and ranks the same. Each
 * vector uses the whole byte range, whatever its scale: only its direction matters.
 */
object SearchVector {

    fun quantize(vector: FloatArray): ByteArray {
        val largest = vector.maxOfOrNull { value -> abs(value) }?.takeIf { it > 0f } ?: 1f
        return ByteArray(vector.size) { i -> (vector[i] / largest * Byte.MAX_VALUE).roundToInt().toByte() }
    }

    /** Cosine similarity of a query of length one with a stored vector. */
    fun similarity(query: FloatArray, stored: ByteArray): Float {
        var dot = 0f
        var squares = 0
        for (i in query.indices) {
            val value = stored[i].toInt()
            dot += query[i] * value
            squares += value * value
        }
        return if (squares == 0) 0f else dot / sqrt(squares.toFloat())
    }
}
