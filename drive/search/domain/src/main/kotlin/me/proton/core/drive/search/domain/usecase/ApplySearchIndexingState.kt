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
import me.proton.core.drive.search.domain.entity.SearchIndexingAction
import javax.inject.Inject

/** Puts indexing in the state the feature flag and the user's settings ask for. */
class ApplySearchIndexingState @Inject constructor(
    private val manager: SearchIndexingManager,
    private val smartSearchModel: SmartSearchModel,
    private val smartSearchIndex: SmartSearchIndex,
) {
    /**
     * @param flagOn the feature flag, null while it is not known
     * @param wifiOnly the setting now
     * @param previousWifiOnly the setting the last time this was called, null the first time
     * @param smartEnabled whether the user turned smart search on
     */
    suspend operator fun invoke(
        userId: UserId,
        flagOn: Boolean?,
        enabled: Boolean,
        wifiOnly: Boolean,
        previousWifiOnly: Boolean?,
        smartEnabled: Boolean = false,
    ) {
        when (SearchIndexingAction.of(flagOn, enabled)) {
            SearchIndexingAction.START -> {
                // The network constraint is fixed when the work is scheduled
                val networkChanged = previousWifiOnly != null && previousWifiOnly != wifiOnly
                if (networkChanged) manager.stop(userId)
                manager.start(userId)
                if (smartEnabled) {
                    // Installing again replaces a queued download, for it to wait for the right network
                    if (networkChanged) smartSearchModel.install(userId) else smartSearchModel.ensureInstalled(userId)
                    smartSearchIndex.update(userId)
                }
            }
            SearchIndexingAction.DISABLE -> {
                smartSearchIndex.remove(userId)
                manager.disable(userId)
                smartSearchModel.release(userId)
            }
            SearchIndexingAction.NONE -> Unit
        }
    }
}
