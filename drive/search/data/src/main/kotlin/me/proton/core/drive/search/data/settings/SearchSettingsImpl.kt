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

package me.proton.core.drive.search.data.settings

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.data.datastore.GetUserDataStore
import me.proton.core.drive.base.data.datastore.GetUserDataStore.Keys
import me.proton.core.drive.search.domain.usecase.SearchSettings
import javax.inject.Inject

class SearchSettingsImpl @Inject constructor(
    private val getUserDataStore: GetUserDataStore,
) : SearchSettings {

    override fun enabled(userId: UserId): Flow<Boolean> = flow {
        emitAll(getUserDataStore(userId).data.map { preferences -> preferences[Keys.searchEnabled] ?: true })
    }.distinctUntilChanged()

    override fun wifiOnly(userId: UserId): Flow<Boolean> = flow {
        emitAll(getUserDataStore(userId).data.map { preferences -> preferences[Keys.searchWifiOnly] ?: false })
    }.distinctUntilChanged()

    override fun smartSearchEnabled(userId: UserId): Flow<Boolean> = flow {
        emitAll(getUserDataStore(userId).data.map { preferences -> preferences[Keys.searchSmartEnabled] ?: false })
    }.distinctUntilChanged()

    override suspend fun setEnabled(userId: UserId, enabled: Boolean) {
        getUserDataStore(userId).edit { preferences -> preferences[Keys.searchEnabled] = enabled }
    }

    override suspend fun setWifiOnly(userId: UserId, wifiOnly: Boolean) {
        getUserDataStore(userId).edit { preferences -> preferences[Keys.searchWifiOnly] = wifiOnly }
    }

    override suspend fun setSmartSearchEnabled(userId: UserId, enabled: Boolean) {
        getUserDataStore(userId).edit { preferences -> preferences[Keys.searchSmartEnabled] = enabled }
    }
}
