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

package me.proton.core.drive.search.domain.embedding

/**
 * Turns a text into a unit length vector of [DIMENSIONS] numbers; texts that mean similar things end up
 * close to each other. Calls block and must not run on the main thread or at the same time.
 */
interface TextEmbedder : AutoCloseable {
    fun embed(text: String): FloatArray

    companion object {
        const val DIMENSIONS = 256
    }
}

interface TextEmbedderFactory {
    /** Loads the model at [modelPath] on [backend]; throws when that backend cannot run it. */
    fun create(modelPath: String, backend: ComputeBackend): TextEmbedder

    /** Removes what loading models left behind, to make their next load quicker. */
    fun clearCache()
}
