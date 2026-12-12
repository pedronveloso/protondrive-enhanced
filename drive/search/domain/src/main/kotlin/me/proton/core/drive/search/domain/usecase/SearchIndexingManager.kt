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

package me.proton.core.drive.search.domain.usecase

import kotlinx.coroutines.flow.Flow
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.domain.entity.SearchIndexStatus

/** Starts, stops and reports the background indexing of a user's files. */
interface SearchIndexingManager {
    /**
     * Schedules indexing, which resumes where it stopped. Does nothing when it is already scheduled, unless
     * [continuing]: a run asking for the one that follows it.
     */
    suspend fun start(userId: UserId, continuing: Boolean = false)

    /** Stops indexing and keeps what was indexed. */
    suspend fun stop(userId: UserId)

    /** Stops indexing and removes the index and what search downloaded. */
    suspend fun disable(userId: UserId)

    fun status(userId: UserId): Flow<SearchIndexStatus>
}
