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

/** Answers queries from a snapshot of the index taken when it was opened. */
interface SearchSession {
    /**
     * Results grouped by containing folder, best first. Empty for a blank query. With the [vector] of the
     * query, names close to it in meaning are found too.
     */
    fun search(query: String, vector: SearchQueryVector? = null): List<SearchResultGroup>

    /** Where [folderId] is, as a short path of the folders above it (see [SearchFolderPath]); empty at the top. */
    fun path(folderId: String): String = ""
}
