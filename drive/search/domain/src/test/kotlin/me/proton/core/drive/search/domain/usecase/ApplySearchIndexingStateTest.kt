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

import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import org.junit.Test

class ApplySearchIndexingStateTest {

    private val userId = UserId("user")
    private val manager = mockk<SearchIndexingManager>(relaxed = true)
    private val model = mockk<SmartSearchModel>(relaxed = true)
    private val index = mockk<SmartSearchIndex>(relaxed = true)
    private val apply = ApplySearchIndexingState(manager, model, index)

    @Test
    fun startsWhenTheFlagAndTheSettingAreOn() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = false, previousWifiOnly = null)

        coVerify(exactly = 1) { manager.start(userId) }
        coVerify(exactly = 0) { manager.stop(any()) }
    }

    @Test
    fun removesEverythingWhenTheUserTurnsSearchOff() = runTest {
        apply(userId, flagOn = true, enabled = false, wifiOnly = false, previousWifiOnly = false)

        coVerify(exactly = 1) { manager.disable(userId) }
        coVerify(exactly = 0) { manager.start(any(), any()) }
    }

    @Test
    fun removesEverythingWhenTheFlagIsOff() = runTest {
        apply(userId, flagOn = false, enabled = true, wifiOnly = false, previousWifiOnly = null)

        coVerify(exactly = 1) { manager.disable(userId) }
    }

    @Test
    fun doesNothingWhileTheFlagIsNotKnown() = runTest {
        apply(userId, flagOn = null, enabled = false, wifiOnly = false, previousWifiOnly = null)

        coVerify(exactly = 0) { manager.start(any(), any()) }
        coVerify(exactly = 0) { manager.stop(any()) }
        coVerify(exactly = 0) { manager.disable(any()) }
    }

    @Test
    fun restartsWhenWifiOnlyChanges() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = true, previousWifiOnly = false)

        coVerifyOrder {
            manager.stop(userId)
            manager.start(userId)
        }
    }

    @Test
    fun doesNotRestartWhenWifiOnlyIsTheSame() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = true, previousWifiOnly = true)

        coVerify(exactly = 0) { manager.stop(any()) }
    }

    @Test
    fun keepsTheSmartSearchModelInstalledWhileSmartSearchIsOn() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = false, previousWifiOnly = null, smartEnabled = true)

        coVerify(exactly = 1) { model.ensureInstalled(userId) }
    }

    @Test
    fun doesNotFetchTheModelWhileSmartSearchIsOff() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = false, previousWifiOnly = null, smartEnabled = false)

        coVerify(exactly = 0) { model.ensureInstalled(any()) }
        coVerify(exactly = 0) { model.install(any()) }
    }

    @Test
    fun queuesTheDownloadAgainWhenWifiOnlyChanges() = runTest {
        apply(userId, flagOn = true, enabled = true, wifiOnly = true, previousWifiOnly = false, smartEnabled = true)

        coVerify(exactly = 1) { model.install(userId) }
    }

    @Test
    fun givesUpTheModelWhenSearchIsTurnedOff() = runTest {
        apply(userId, flagOn = true, enabled = false, wifiOnly = false, previousWifiOnly = false, smartEnabled = true)

        coVerify(exactly = 1) { index.remove(userId) }
        coVerify(exactly = 1) { model.release(userId) }
    }
}
