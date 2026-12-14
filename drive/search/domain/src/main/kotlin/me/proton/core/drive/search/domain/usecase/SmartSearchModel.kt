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
import me.proton.core.drive.search.domain.entity.SmartSearchModelState

/** The on-device model that lets search find names by meaning. Nothing is fetched until asked for. */
interface SmartSearchModel {
    /** What this phone can run the model on, best first. Empty where smart search is not offered. */
    val supportedBackends: List<ComputeBackend>

    /** Estimated bytes [install] may download with fallback, or zero when it can reuse the model. */
    suspend fun estimatedDownloadSizeBytes(): Long

    val state: Flow<SmartSearchModelState>

    /** Downloads the model, checks that it works and keeps it for [userId]. Also retries after a failure. */
    suspend fun install(userId: UserId)

    /** Does what [install] does if the model is missing, but leaves a failure for the user to retry. */
    suspend fun ensureInstalled(userId: UserId)

    /** Replaces a queued download when [userId] changes the Wi-Fi setting. */
    suspend fun updateDownloadConstraints(userId: UserId)

    /** [userId] no longer needs the model: it is deleted once no account does. */
    suspend fun release(userId: UserId)
}
