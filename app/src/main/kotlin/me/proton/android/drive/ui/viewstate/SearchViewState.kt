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

package me.proton.android.drive.ui.viewstate

import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.drivelink.domain.entity.DriveLink

/** Results found in one folder. [folder] is null for the top of My files. */
data class SearchGroup(
    val folder: DriveLink.Folder?,
    /** Where the folder is, empty at the top. */
    val path: String,
    val rows: List<DriveLink>,
)

data class SearchViewState(
    val query: String = "",
    val groups: List<SearchGroup> = emptyList(),
    /** The index is not open yet. */
    val isLoading: Boolean = true,
    /** Files that can already be found while the rest is still being indexed, null once it is complete. */
    val itemsReadyWhileIndexing: Long? = null,
    /** The hardware smart search runs on, null when names are only matched by their letters. */
    val smartSearch: ComputeBackend? = null,
) {
    val hasQuery: Boolean get() = query.isNotBlank()
}
