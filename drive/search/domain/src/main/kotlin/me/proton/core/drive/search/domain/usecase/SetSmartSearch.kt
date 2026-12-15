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
import javax.inject.Inject

/** The user turns smart search on, which fetches its model, or off, which gives the model up. */
class SetSmartSearch @Inject constructor(
    private val settings: SearchSettings,
    private val model: SmartSearchModel,
    private val index: SmartSearchIndex,
) {
    suspend operator fun invoke(userId: UserId, enabled: Boolean) {
        settings.setSmartSearchEnabled(userId, enabled)
        if (enabled) {
            model.install(userId)
            // With the model already there, no download will queue the names
            index.update(userId)
        } else {
            index.remove(userId)
            model.release(userId)
        }
    }
}
