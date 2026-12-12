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

package me.proton.core.drive.search.domain.repository

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.link.domain.entity.LinkId

/**
 * Keeps track of the link rows that exist only because search downloaded them, so that turning search off can give
 * the space back without touching anything the user relies on.
 */
interface SearchDataRepository {
    /**
     * Runs [save], which must persist [linkIds], and records the ones that were not stored before.
     * Every write of the search crawler has to go through here.
     */
    suspend fun saveAndTrack(userId: UserId, linkIds: List<LinkId>, save: suspend () -> Unit)

    /**
     * Deletes everything search stored for [userId]. A downloaded link is kept while it, or anything below it,
     * has local state (offline, upload, backup, share, ...); a later call removes it once that state is gone.
     */
    /** False when search left nothing behind: there is nothing to remove. */
    suspend fun hasSearchData(userId: UserId): Boolean

    suspend fun removeSearchData(userId: UserId)
}
