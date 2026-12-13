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

package me.proton.core.drive.search.data.manager

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.domain.usecase.SearchSettings
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchIndexingManagerImplTest {

    private val userId = UserId("user")
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
    }

    private fun manager(wifiOnly: Boolean) = SearchIndexingManagerImpl(
        appContext = context,
        settings = mockk<SearchSettings> { every { this@mockk.wifiOnly(userId) } returns flowOf(wifiOnly) },
        searchDataRepository = mockk(),
        notifier = mockk(),
        getMainShare = mockk(),
        db = mockk(),
    )

    private fun requiredNetwork(): NetworkType = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(SearchIndexingManagerImpl.uniqueName(userId)).get()
        .single().constraints.requiredNetworkType

    @Test
    fun anyNetworkByDefault() = runTest {
        manager(wifiOnly = false).start(userId, continuing = false)

        assertEquals(NetworkType.CONNECTED, requiredNetwork())
    }

    @Test
    fun wifiOnlyRequiresAnUnmeteredNetwork() = runTest {
        manager(wifiOnly = true).start(userId, continuing = false)

        assertEquals(NetworkType.UNMETERED, requiredNetwork())
    }
}
