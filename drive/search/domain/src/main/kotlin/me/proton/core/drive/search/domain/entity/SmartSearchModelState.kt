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

import me.proton.core.drive.search.domain.embedding.ComputeBackend

/** Where the on-device model for smart search stands. It is one per device, shared by the accounts. */
sealed interface SmartSearchModelState {
    data object NotInstalled : SmartSearchModelState

    /** Queued until there is a network the settings allow and enough battery. */
    data object Waiting : SmartSearchModelState

    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : SmartSearchModelState

    /** Downloaded; being loaded to see that it gives sensible answers on this phone. */
    data object Checking : SmartSearchModelState

    data class Ready(val backend: ComputeBackend) : SmartSearchModelState

    data class Failed(val reason: Reason) : SmartSearchModelState

    enum class Reason {
        /** Not enough free space */
        STORAGE,

        /** The file could not be fetched, or was not the expected one */
        DOWNLOAD,

        /** The model would not run on anything this phone has */
        UNSUPPORTED,
    }
}
