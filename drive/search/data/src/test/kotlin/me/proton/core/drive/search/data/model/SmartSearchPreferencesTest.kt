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

package me.proton.core.drive.search.data.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import me.proton.core.drive.search.domain.embedding.ComputeBackend.GPU
import me.proton.core.drive.search.domain.embedding.ComputeBackend.NPU
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartSearchPreferencesTest {

    private val shared = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("test", 0)

    private fun preferences(version: Long = 1) = SmartSearchPreferences(shared, version)

    @Test
    fun `a load that takes the app down twice gives the backend up`() {
        // A new instance each time: a process that died never said the load ended
        assertTrue(preferences().beginLoad(NPU))
        assertTrue(preferences().beginLoad(NPU))
        assertFalse(preferences().beginLoad(NPU))

        assertTrue(preferences().hasFailed(NPU))
    }

    @Test
    fun `a load that ends is forgotten`() {
        repeat(3) {
            assertTrue(preferences().beginLoad(NPU))
            preferences().endLoad()
        }

        assertFalse(preferences().hasFailed(NPU))
    }

    @Test
    fun `the next version of the app tries a failed backend again`() {
        preferences().markFailed(NPU)

        assertFalse(preferences(version = 2).hasFailed(NPU))
    }

    @Test
    fun `failing the verified backend unverifies it, and reset keeps only the users`() {
        val preferences = preferences()
        preferences.addUser("user")
        preferences.verifiedBackend = GPU

        preferences.markFailed(GPU)
        assertEquals(null, preferences.verifiedBackend)

        preferences.reset()
        assertEquals(setOf("user"), preferences.users)
        assertFalse(preferences.hasFailed(GPU))
    }
}
