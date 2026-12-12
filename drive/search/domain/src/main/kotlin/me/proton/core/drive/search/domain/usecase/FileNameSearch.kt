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

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.domain.entity.SearchSession

/** Search of file names in "My files" through an encrypted on-device index. */
interface FileNameSearch {
    /** Indexes links that are new or renamed, returns how many entries were written. */
    suspend fun index(userId: UserId): Int

    /** Loads the index in memory; drop the session when the search screen closes. */
    suspend fun open(userId: UserId): SearchSession
}
