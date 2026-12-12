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

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.announce.event.domain.entity.Event
import me.proton.core.drive.announce.event.domain.usecase.AnnounceEvent
import me.proton.core.drive.search.domain.entity.SearchIndexStatus
import me.proton.core.drive.search.domain.usecase.SearchIndexingNotifier
import javax.inject.Inject

/** Shows the progress through the notification events of the app. */
class AnnounceSearchIndexingNotifier @Inject constructor(
    private val announceEvent: AnnounceEvent,
) : SearchIndexingNotifier {

    override suspend fun update(userId: UserId, status: SearchIndexStatus) {
        announceEvent(userId, event(status, finished = false))
    }

    override suspend fun dismiss(userId: UserId) {
        announceEvent(userId, event(SearchIndexStatus(0, 0, 0), finished = true))
    }

    private fun event(status: SearchIndexStatus, finished: Boolean) = Event.SearchIndexing(
        filesIndexed = status.filesIndexed,
        foldersListed = status.foldersListed,
        foldersPending = status.foldersPending,
        finished = finished,
    )
}
