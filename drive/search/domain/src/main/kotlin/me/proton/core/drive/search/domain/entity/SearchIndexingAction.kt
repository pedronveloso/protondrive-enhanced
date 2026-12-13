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

/** What indexing should do, given the feature flag and the user's setting. */
enum class SearchIndexingAction {
    START,

    /** Stop and remove what indexing stored. */
    DISABLE,

    /** Not decided yet: leave things as they are. */
    NONE;

    companion object {
        /**
         * @param flagOn the feature flag, null while it is not known: a flag that was not fetched yet must not
         * wipe an index.
         * @param enabledByUser the user's setting, on by default
         */
        fun of(flagOn: Boolean?, enabledByUser: Boolean): SearchIndexingAction = when {
            flagOn == null -> NONE
            flagOn && enabledByUser -> START
            else -> DISABLE
        }
    }
}
