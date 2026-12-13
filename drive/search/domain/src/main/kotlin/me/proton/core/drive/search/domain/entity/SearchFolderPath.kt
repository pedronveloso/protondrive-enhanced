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

/** Writes the location of a folder as a short path. */
object SearchFolderPath {

    const val SEPARATOR = " / "
    const val ELLIPSIS = "…"

    /**
     * @param names folder names from the top folder down to the folder itself, without the root
     * @return "Taxes / 2024", or "… / Taxes / 2024" when more than [maxSegments] folders would show; empty for
     * a file at the top
     */
    fun format(names: List<String>, maxSegments: Int = DEFAULT_MAX_SEGMENTS): String =
        if (names.size <= maxSegments) {
            names.joinToString(SEPARATOR)
        } else {
            (listOf(ELLIPSIS) + names.takeLast(maxSegments)).joinToString(SEPARATOR)
        }

    private const val DEFAULT_MAX_SEGMENTS = 2
}
