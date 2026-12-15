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

import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.TextEmbedder
import me.proton.core.drive.search.domain.embedding.TextEmbedderFactory

/** Stands in for the model: the query and the name it should match point the same way. */
class FakeTextEmbedderFactory : TextEmbedderFactory {
    /** Backends that throw when loading */
    val broken = mutableSetOf<ComputeBackend>()

    /** Backends that load and answer nonsense */
    val wrong = mutableSetOf<ComputeBackend>()

    val loaded = mutableListOf<ComputeBackend>()
    var closed = 0

    override fun create(modelPath: String, backend: ComputeBackend): TextEmbedder {
        check(backend !in broken) { "cannot load" }
        loaded += backend
        return object : TextEmbedder {
            override fun embed(text: String) = FloatArray(TextEmbedder.DIMENSIONS).also { vector ->
                // Wrong backends get the two names the wrong way round
                val isDocument = text.startsWith("title:")
                val unrelated = isDocument && ("tax_return" in text) != (backend in wrong)
                vector[if (unrelated) 1 else 0] = 1f
            }

            override fun close() {
                closed++
            }
        }
    }

    override fun clearCache() = Unit
}
