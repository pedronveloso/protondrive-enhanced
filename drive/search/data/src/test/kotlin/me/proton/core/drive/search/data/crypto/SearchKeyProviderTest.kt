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

package me.proton.core.drive.search.data.crypto

import kotlinx.coroutines.test.runTest
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.search.data.index.FakeSearchKeyWrapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchKeyProviderTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val wrapper = CountingWrapper()
    private val provider by lazy { SearchKeyProvider(db, wrapper) }

    @Before
    fun setUp() = runTest { database.myFiles {} }

    @Test
    fun theKeyStoreIsAskedOnlyOnce() = runTest {
        val created = provider.getOrCreate(userId)

        assertArrayEquals(created.encoded, provider.get(userId)!!.encoded)
        assertArrayEquals(created.encoded, provider.get(userId)!!.encoded)
        assertEquals(0, wrapper.unwraps)
    }

    @Test
    fun aKeyReadFromTheDatabaseIsUnwrappedOnceThenKept() = runTest {
        val created = SearchKeyProvider(db, wrapper).getOrCreate(userId)

        assertArrayEquals(created.encoded, provider.get(userId)!!.encoded)
        provider.get(userId)

        assertEquals(1, wrapper.unwraps)
    }

    @Test
    fun aKeyRemovedFromTheDatabaseIsNotServedFromMemory() = runTest {
        provider.getOrCreate(userId)
        db.searchKeyDao.deleteAll(userId)

        assertNull(provider.get(userId))
    }

    @Test
    fun aKeyReplacedInTheDatabaseIsNotServedFromMemory() = runTest {
        val first = provider.getOrCreate(userId)
        // Another provider (another process, a restore) writes a new key
        db.searchKeyDao.deleteAll(userId)
        val second = SearchKeyProvider(db, wrapper).getOrCreate(userId)

        assertNotEquals(first.encoded.toList(), second.encoded.toList())
        assertArrayEquals(second.encoded, provider.get(userId)!!.encoded)
    }

    @Test
    fun aKeyThatCannotBeUnwrappedIsNotKept() = runTest {
        SearchKeyProvider(db, wrapper).getOrCreate(userId)
        wrapper.broken = true

        assertNull(provider.get(userId))
        wrapper.broken = false
        assertArrayEquals(provider.get(userId)!!.encoded, provider.get(userId)!!.encoded)
    }

    private class CountingWrapper : SearchKeyWrapper {
        private val delegate = FakeSearchKeyWrapper()
        var unwraps = 0
        var broken
            get() = delegate.broken
            set(value) { delegate.broken = value }

        override fun wrap(plain: ByteArray) = delegate.wrap(plain)

        override fun unwrap(wrapped: SearchKeyWrapper.Wrapped): ByteArray {
            unwraps++
            return delegate.unwrap(wrapped)
        }
    }
}
