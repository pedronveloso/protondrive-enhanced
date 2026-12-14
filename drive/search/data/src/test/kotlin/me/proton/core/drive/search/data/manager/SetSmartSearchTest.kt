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

import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SetSmartSearch
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import org.junit.Test

class SetSmartSearchTest {
    @Test
    fun `enabling starts setup and disabling removes the account's smart search data`() = runTest {
        val settings = mockk<SearchSettings>(relaxed = true)
        val model = mockk<SmartSearchModel>(relaxed = true)
        val index = mockk<SmartSearchIndex>(relaxed = true)
        val setSmartSearch = SetSmartSearch(settings, model, index)
        val userId = UserId("user")

        setSmartSearch(userId, true)
        setSmartSearch(userId, false)

        coVerifyOrder {
            settings.setSmartSearchEnabled(userId, true)
            model.install(userId)
            index.update(userId)
            settings.setSmartSearchEnabled(userId, false)
            index.remove(userId)
            model.release(userId)
        }
    }
}
