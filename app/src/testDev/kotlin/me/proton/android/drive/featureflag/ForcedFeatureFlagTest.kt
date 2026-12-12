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

package me.proton.android.drive.featureflag

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.provider.ConfigurationProvider
import me.proton.core.drive.feature.flag.domain.entity.FeatureFlag
import me.proton.core.drive.feature.flag.domain.entity.FeatureFlagId.Companion.driveAndroidFileNameSearch
import me.proton.core.drive.feature.flag.domain.entity.FeatureFlagId.Companion.driveAndroidTabTransitions
import me.proton.core.drive.feature.flag.domain.repository.FeatureFlagRepository
import me.proton.core.drive.feature.flag.domain.usecase.GetFeatureFlagFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class ForcedFeatureFlagTest {

    private val userId = UserId("user")
    private val repository = mockk<FeatureFlagRepository>(relaxed = true)

    private fun getFlow(forced: Set<String>) = GetFeatureFlagFlow(
        featureFlagRepository = repository,
        configurationProvider = mockk<ConfigurationProvider>(relaxed = true) {
            every { forcedEnabledFeatureFlags } returns forced
        },
    )

    @Test
    fun aForcedFlagIsEnabledWithoutAskingTheServer() = runTest {
        val flag = getFlow(setOf("DriveAndroidFileNameSearch"))(driveAndroidFileNameSearch(userId)).first()

        assertEquals(FeatureFlag.State.ENABLED, flag.state)
    }

    @Test
    fun otherFlagsAreNotForced() = runTest {
        val flag = getFlow(setOf("DriveAndroidFileNameSearch"))(driveAndroidTabTransitions(userId)).first()

        assertEquals(FeatureFlag.State.NOT_FOUND, flag.state)
    }

    @Test
    fun nothingIsForcedByDefault() = runTest {
        val flag = getFlow(emptySet())(driveAndroidFileNameSearch(userId)).first()

        assertEquals(FeatureFlag.State.NOT_FOUND, flag.state)
    }
}
