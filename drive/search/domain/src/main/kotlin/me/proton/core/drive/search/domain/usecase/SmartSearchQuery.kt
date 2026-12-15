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
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.entity.SearchQueryVector

/** What the search screen needs from the model. */
interface SmartSearchQuery {
    /** The hardware the model runs on, null when smart search is off or not ready. */
    fun backend(userId: UserId): Flow<ComputeBackend?>

    /** How many names can be found by meaning, changing as the others are done. */
    fun readyCount(userId: UserId): Flow<Long>

    /** Gets searching ready: the model downloaded and loaded, and the new names queued. */
    suspend fun prepare(userId: UserId)

    /** Null when smart search is off or the model cannot be used. */
    suspend fun vector(userId: UserId, query: String): SearchQueryVector?
}
