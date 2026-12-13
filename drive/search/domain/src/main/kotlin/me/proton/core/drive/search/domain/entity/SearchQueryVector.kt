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

package me.proton.core.drive.search.domain.entity

/** What the model made of a query, with how to read the similarity of a name to it. */
class SearchQueryVector(
    val values: FloatArray,
    /** Only vectors of the same space can be compared. */
    val space: String,
    /** A name less similar than this is unrelated. */
    val floor: Float,
    /** A name this similar is as close as it gets. */
    val ceiling: Float,
) {
    /** From 0 at the floor to 1 at the ceiling. */
    fun strength(similarity: Float): Float = ((similarity - floor) / (ceiling - floor)).coerceIn(0f, 1f)
}
