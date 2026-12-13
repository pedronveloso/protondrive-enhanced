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

package me.proton.core.drive.search.data.manager

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.announce.event.domain.usecase.AnnounceEvent
import me.proton.core.drive.search.domain.entity.SearchIndexStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnounceSearchIndexingNotifierTest {

    private val userId = UserId("user")
    private val announced = slot<Event>()
    private val announceEvent = mockk<AnnounceEvent> {
        coEvery { this@mockk(userId, capture(announced)) } returns Result.success(Unit)
    }
    private val notifier = AnnounceSearchIndexingNotifier(announceEvent)

    @Test
    fun updateAnnouncesTheCounts() = runTest {
        notifier.update(userId, SearchIndexStatus(itemsIndexed = 120, foldersListed = 3, foldersPending = 9))

        val event = announced.captured as Event.SearchIndexing
        assertEquals(120L, event.itemsIndexed)
        assertEquals(3L, event.foldersListed)
        assertEquals(9L, event.foldersPending)
        assertFalse(event.finished)
    }

    @Test
    fun dismissAnnouncesTheEnd() = runTest {
        notifier.dismiss(userId)

        assertTrue((announced.captured as Event.SearchIndexing).finished)
        coVerify(exactly = 1) { announceEvent(userId, any<Event>()) }
    }
}
