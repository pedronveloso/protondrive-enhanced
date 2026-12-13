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

data class SearchIndexStatus(
    /** Files and folders whose name can be searched. */
    val itemsIndexed: Long,
    val foldersListed: Long,
    val foldersPending: Long,
) {
    val isComplete: Boolean get() = foldersPending == 0L && foldersListed > 0L

    /**
     * Share of known folders already listed, or null before the first one is: the total grows as
     * folders are discovered, so this is an estimate.
     */
    val progress: Float?
        get() = (foldersListed + foldersPending).takeIf { total -> foldersListed > 0L && total > 0L }
            ?.let { total -> foldersListed.toFloat() / total }
}
