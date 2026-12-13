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

/** The user's choices for search. */
interface SearchSettings {
    /** Search, and the indexing it needs, is on unless the user turned it off. */
    fun enabled(userId: UserId): Flow<Boolean>

    /** Indexing runs on unmetered networks only. Off by default. */
    fun wifiOnly(userId: UserId): Flow<Boolean>

    /** Search by meaning with an on-device model. Off unless the user turned it on. */
    fun smartSearchEnabled(userId: UserId): Flow<Boolean>

    suspend fun setEnabled(userId: UserId, enabled: Boolean)

    suspend fun setWifiOnly(userId: UserId, wifiOnly: Boolean)

    suspend fun setSmartSearchEnabled(userId: UserId, enabled: Boolean)
}
