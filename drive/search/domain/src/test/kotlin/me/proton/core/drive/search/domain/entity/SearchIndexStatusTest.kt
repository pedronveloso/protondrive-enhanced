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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexStatusTest {

    @Test
    fun noProgressBeforeTheFirstFolderIsListed() =
        assertNull(SearchIndexStatus(itemsIndexed = 0, foldersListed = 0, foldersPending = 1).progress)

    @Test
    fun progressIsTheShareOfFoldersListed() =
        assertEquals(0.25f, SearchIndexStatus(itemsIndexed = 10, foldersListed = 1, foldersPending = 3).progress)

    @Test
    fun completeWhenNothingIsPending() {
        assertTrue(SearchIndexStatus(itemsIndexed = 10, foldersListed = 4, foldersPending = 0).isComplete)
        assertEquals(1f, SearchIndexStatus(itemsIndexed = 10, foldersListed = 4, foldersPending = 0).progress)
    }

    @Test
    fun notCompleteBeforeAnythingIsListed() =
        assertFalse(SearchIndexStatus(itemsIndexed = 0, foldersListed = 0, foldersPending = 0).isComplete)
}
