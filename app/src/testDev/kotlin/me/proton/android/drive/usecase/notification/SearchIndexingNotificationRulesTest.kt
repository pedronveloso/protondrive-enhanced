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

package me.proton.android.drive.usecase.notification

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.notification.domain.entity.Channel
import me.proton.core.drive.notification.domain.entity.NotificationId
import me.proton.core.drive.notification.domain.repository.NotificationRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexingNotificationRulesTest {

    private val userId = UserId("user")
    private val progress = Event.SearchIndexing(filesIndexed = 10, foldersListed = 1, foldersPending = 2)
    private val finished = Event.SearchIndexing(filesIndexed = 0, foldersListed = 0, foldersPending = 0, finished = true)
    private val notificationId = CreateUserNotificationId()(userId, progress)

    private fun repository(stored: Event?) = mockk<NotificationRepository> {
        coEvery { getNotificationEvent(any(), any()) } returns stored
    }

    @Test
    fun progressUsesTheBackgroundChannel() {
        assertEquals(Channel.Type.BACKGROUND, (notificationId as NotificationId.User).channel.type)
    }

    @Test
    fun progressIsAlwaysShown() = runTest {
        assertTrue(AcceptNotificationEvent(repository(stored = null))(notificationId, progress))
    }

    @Test
    fun theEndIsIgnoredWhenNothingIsShown() = runTest {
        assertFalse(AcceptNotificationEvent(repository(stored = null))(notificationId, finished))
    }

    @Test
    fun theEndIsAcceptedWhenProgressIsShown() = runTest {
        assertTrue(AcceptNotificationEvent(repository(stored = progress))(notificationId, finished))
    }

    @Test
    fun onlyTheEndCancelsTheNotification() = runTest {
        val rule = ShouldCancelNotification(repository(stored = progress))

        assertFalse(rule(notificationId, progress))
        assertTrue(rule(notificationId, finished))
    }
}
