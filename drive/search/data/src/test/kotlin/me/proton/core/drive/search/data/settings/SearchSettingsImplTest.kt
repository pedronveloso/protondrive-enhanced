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

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.data.datastore.GetUserDataStore
import me.proton.core.drive.base.domain.provider.StorageLocationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchSettingsImplTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val userId = UserId("user")
    private val settings by lazy {
        val storage = mockk<StorageLocationProvider> {
            coEvery { getPermanentFolder(any(), any()) } answers { folder.newFolder() }
        }
        SearchSettingsImpl(GetUserDataStore(storage))
    }

    @Test
    fun searchIsOnByDefault() = runTest {
        assertEquals(true, settings.enabled(userId).first())
    }

    @Test
    fun wifiOnlyIsOffByDefault() = runTest {
        assertEquals(false, settings.wifiOnly(userId).first())
    }

    @Test
    fun choicesAreKept() = runTest {
        settings.setEnabled(userId, false)
        settings.setWifiOnly(userId, true)

        assertEquals(false, settings.enabled(userId).first())
        assertEquals(true, settings.wifiOnly(userId).first())
    }
}
