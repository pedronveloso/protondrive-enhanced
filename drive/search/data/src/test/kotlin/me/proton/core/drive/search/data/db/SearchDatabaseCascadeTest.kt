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

package me.proton.core.drive.search.data.db

import kotlinx.coroutines.test.runTest
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.db.test.file
import me.proton.core.drive.db.test.folder
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.search.data.db.entity.SearchCrawlFolderEntity
import me.proton.core.drive.search.data.db.entity.SearchDownloadedLinkEntity
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity
import me.proton.core.drive.search.data.db.entity.SearchKeyEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchDatabaseCascadeTest {
    @get:Rule
    val database = DriveDatabaseRule()

    @Test
    fun deletingAFolderRemovesTheSearchRowsOfItsSubtree() = runTest {
        database.myFiles {
            folder("folder-id") {
                file("file-id")
            }
        }
        val shareId = mainShareId.id
        database.db.searchCrawlFolderDao.insertOrUpdate(
            SearchCrawlFolderEntity(userId, shareId, "folder-id", 0, null, 0, 0L, 0L)
        )
        database.db.searchIndexEntryDao.insertOrUpdate(
            SearchIndexEntryEntity(userId, shareId, "file-id", "fingerprint", null, 0)
        )

        database.db.driveLinkDao.delete(userId, shareId, listOf("folder-id"))

        assertEquals(0, database.db.searchIndexEntryDao.getAll(userId).size)
        assertEquals(0, database.db.searchCrawlFolderDao.getAll(userId).size)
    }

    @Test
    fun removingTheAccountRemovesAllTheSearchRows() = runTest {
        database.myFiles {
            folder("folder-id") {
                file("file-id")
            }
        }
        val db = database.db
        val shareId = mainShareId.id
        db.searchCrawlFolderDao.insertOrUpdate(SearchCrawlFolderEntity(userId, shareId, "folder-id", 0, null, 0, 0L, 0L))
        db.searchIndexEntryDao.insertOrUpdate(SearchIndexEntryEntity(userId, shareId, "file-id", "fingerprint", null, 0))
        db.searchDownloadedLinkDao.insertOrIgnore(SearchDownloadedLinkEntity(userId, shareId, "file-id"))
        db.searchKeyDao.insertOrUpdate(SearchKeyEntity(userId, ByteArray(32), ByteArray(12)))

        db.accountDao().delete(userId)

        assertEquals(0, db.searchIndexEntryDao.getAll(userId).size)
        assertEquals(0, db.searchCrawlFolderDao.getAll(userId).size)
        assertEquals(0, db.searchDownloadedLinkDao.getAll(userId).size)
        assertEquals(0, db.searchKeyDao.getAll(userId).size)
    }
}
