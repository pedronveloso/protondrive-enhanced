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
import me.proton.core.drive.search.domain.entity.SmartSearchProgress

/** What the model made of each indexed name, stored encrypted like the names. */
interface SmartSearchIndex {
    /** Queues the names not done yet. Does nothing unless smart search is on and its model ready. */
    suspend fun update(userId: UserId)

    suspend fun stop(userId: UserId)

    /** Stops, then deletes what is stored for the account. */
    suspend fun remove(userId: UserId)

    fun progress(userId: UserId): Flow<SmartSearchProgress>
}
