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
import org.junit.Test

class SearchIndexingActionTest {

    @Test
    fun startsWhenFlagAndSettingAreOn() = assertEquals(SearchIndexingAction.START, SearchIndexingAction.of(true, true))

    @Test
    fun removesWhenTheUserTurnedSearchOff() = assertEquals(SearchIndexingAction.DISABLE, SearchIndexingAction.of(true, false))

    @Test
    fun removesWhenTheFlagIsOff() {
        assertEquals(SearchIndexingAction.DISABLE, SearchIndexingAction.of(false, true))
        assertEquals(SearchIndexingAction.DISABLE, SearchIndexingAction.of(false, false))
    }

    @Test
    fun anUnknownFlagChangesNothing() {
        assertEquals(SearchIndexingAction.NONE, SearchIndexingAction.of(null, true))
        assertEquals(SearchIndexingAction.NONE, SearchIndexingAction.of(null, false))
    }
}
