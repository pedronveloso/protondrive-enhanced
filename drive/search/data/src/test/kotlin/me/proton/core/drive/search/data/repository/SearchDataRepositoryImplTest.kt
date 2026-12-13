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

package me.proton.core.drive.search.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import kotlinx.coroutines.test.runTest
import me.proton.core.drive.db.test.DriveDatabaseRule
import me.proton.core.drive.search.data.engine.SearchNameCache
import me.proton.core.drive.db.test.NullableLinkEntity
import me.proton.core.drive.db.test.file
import me.proton.core.drive.db.test.folder
import me.proton.core.drive.db.test.mainShareId
import me.proton.core.drive.db.test.myFiles
import me.proton.core.drive.db.test.userId
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.search.data.db.entity.SearchIndexEntryEntity
import me.proton.core.drive.search.data.db.entity.SearchKeyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchDataRepositoryImplTest {
    @get:Rule
    val database = DriveDatabaseRule()

    private val db get() = database.db
    private val nameCache = SearchNameCache()
    private val repository by lazy { SearchDataRepositoryImpl(db, nameCache) }
    private val shareId = mainShareId.id

    @Before
    fun setUp() = runTest {
        database.myFiles {}
        // Stored before search ran
        download(folder("browsed", parent = "root-id"), track = false)
    }

    @Test
    fun removesOnlyWhatSearchDownloaded() = runTest {
        download(folder("folder", parent = "root-id"))
        download(file("file", parent = "folder"))
        download(file("browsed-file", parent = "browsed"))

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed"), storedLinks())
    }

    @Test
    fun hasSearchDataOnlyWhenSearchLeftSomething() = runTest {
        assertEquals(false, repository.hasSearchData(userId))

        download(folder("folder", parent = "root-id"))
        assertEquals(true, repository.hasSearchData(userId))

        repository.removeSearchData(userId)
        assertEquals(false, repository.hasSearchData(userId))
    }

    @Test
    fun aLinkAlreadyStoredIsNotTrackedWhenDownloadedAgain() = runTest {
        download(folder("browsed", parent = "root-id"), file("new", parent = "browsed"))

        assertEquals(listOf("new"), db.searchDownloadedLinkDao.getAll(userId).map { it.linkId })
    }

    @Test
    fun aLinkThatSaveSkippedDoesNotFailTheBatch() = runTest {
        val saved = folder("saved", parent = "root-id")
        val skipped = file("skipped", parent = "saved")

        repository.saveAndTrack(userId, listOf(saved.id, skipped.id)) {
            db.driveLinkDao.insertOrUpdate(saved.entity)
        }

        assertEquals(listOf("saved"), db.searchDownloadedLinkDao.getAll(userId).map { it.linkId })
    }

    @Test
    fun nothingIsTrackedWhenSavingFails() = runTest {
        val link = folder("folder", parent = "root-id")

        val result = runCatching {
            repository.saveAndTrack(userId, listOf(link.id)) {
                db.driveLinkDao.insertOrUpdate(link.entity)
                error("save failed")
            }
        }

        assertTrue(result.isFailure)
        assertEquals(setOf("root-id", "browsed"), storedLinks())
        assertTrue(db.searchDownloadedLinkDao.getAll(userId).isEmpty())
    }

    @Test
    fun anOfflineFileKeepsItselfAndItsFolders() = runTest {
        download(folder("a", parent = "root-id"))
        download(folder("b", parent = "a"))
        download(file("offline", parent = "b"))
        download(file("sibling", parent = "b"))
        markOffline("offline")

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed", "a", "b", "offline"), storedLinks())
    }

    @Test
    fun keptLinksAreRemovedOnceTheirLocalStateIsGone() = runTest {
        download(folder("a", parent = "root-id"))
        download(file("offline", parent = "a"))
        markOffline("offline")
        repository.removeSearchData(userId)

        execute("DELETE FROM LinkOfflineEntity")
        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed"), storedLinks())
    }

    @Test
    fun aRecentlyAccessedFileIsKept() = runTest {
        download(file("recent", parent = "root-id"))
        execute(
            "INSERT INTO RecentlyAccessedEntity (user_id, share_id, link_id, volume_id, access_time) " +
                "VALUES ('${userId.id}', '$shareId', 'recent', 'volume-id', 1)"
        )

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed", "recent"), storedLinks())
    }

    @Test
    fun aTrashedFileIsKept() = runTest {
        download(file("trashed", parent = "root-id"))
        execute(
            "INSERT INTO LinkTrashStateEntity (user_id, volume_id, share_id, link_id, state) " +
                "VALUES ('${userId.id}', 'volume-id', '$shareId', 'trashed', 'TRASHED')"
        )

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed", "trashed"), storedLinks())
    }

    @Test
    fun theTargetFolderOfAPendingBackupIsKept() = runTest {
        download(folder("backup", parent = "root-id"))
        execute(
            "INSERT INTO InitialBackupEntity (user_id, share_id, parent_id, creation_time) " +
                "VALUES ('${userId.id}', '$shareId', 'backup', 1)"
        )

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed", "backup"), storedLinks())
    }

    @Test
    fun aFolderThatLosesChildrenWillBeListedAgain() = runTest {
        markFetched("root-id")
        markFetched("browsed")
        download(file("new", parent = "browsed"))

        repository.removeSearchData(userId)

        assertNull(fetchedAt("browsed"))
        assertEquals(1L, fetchedAt("root-id"))
    }

    @Test
    fun removesTheIndexAndTheKey() = runTest {
        db.searchIndexEntryDao.insertOrUpdate(
            SearchIndexEntryEntity(userId, shareId, "browsed", "fingerprint", null, 0)
        )
        db.searchKeyDao.insertOrUpdate(SearchKeyEntity(userId, byteArrayOf(1), byteArrayOf(2)))

        repository.removeSearchData(userId)

        assertTrue(db.searchIndexEntryDao.getAll(userId).isEmpty())
        assertTrue(db.searchKeyDao.getAll(userId).isEmpty())
    }

    @Test
    fun handlesMoreLinksThanOneStatementTakes() = runTest {
        val files = (1..1_200).map { index -> file("file-$index", parent = "root-id") }
        download(*files.toTypedArray())

        repository.removeSearchData(userId)

        assertEquals(setOf("root-id", "browsed"), storedLinks())
    }

    /** Fails when a table starts referencing links without search deciding whether it blocks removal. */
    @Test
    fun everyTableReferencingLinksIsClassified() {
        val refetchable = setOf(
            "LinkEntity",
            "LinkFilePropertiesEntity",
            "LinkFolderPropertiesEntity",
            "LinkAlbumPropertiesEntity",
            "LinkTagEntity",
            "FolderMetadataEntity",
            "DriveLinkRemoteKeyEntity",
            "SearchIndexEntryEntity",
            "SearchCrawlFolderEntity",
            "SearchDownloadedLinkEntity",
            "SearchEmbeddingEntity",
        )
        val blocking = setOf(
            "LinkOfflineEntity",
            "LinkDownloadStateEntity",
            "LinkDownloadFileSignatureVerificationFailedEntity",
            "FileDownloadEntity",
            "ParentLinkDownloadEntity",
            "LinkTrashStateEntity",
            "TrashWorkEntity",
            "LinkSelectionEntity",
            "RecentlyAccessedEntity",
            "UploadStatsEntity",
            "AddToAlbumEntity",
            "DeviceEntity",
            "BackupConfigurationEntity",
            "BackupDuplicateEntity",
            "BackupErrorEntity",
            "BackupFileEntity",
            "BackupFolderEntity",
        )

        val referencing = strings("SELECT name FROM sqlite_master WHERE type = 'table'", 0).filter { table ->
            "LinkEntity" in strings("PRAGMA foreign_key_list(`$table`)", 2)
        }

        assertEquals(emptySet<String>(), referencing.toSet() - refetchable - blocking)
    }

    private class Download(val id: LinkId, val entity: me.proton.core.drive.link.data.db.entity.LinkEntity)

    private fun folder(id: String, parent: String) = Download(
        id = FolderId(mainShareId, id),
        entity = NullableLinkEntity(userId = userId, shareId = shareId, id = id, parentId = parent, type = 1L, signatureAddress = ""),
    )

    private fun file(id: String, parent: String) = Download(
        id = FileId(mainShareId, id),
        entity = NullableLinkEntity(userId = userId, shareId = shareId, id = id, parentId = parent, type = 2L, signatureAddress = ""),
    )

    private suspend fun download(vararg downloads: Download, track: Boolean = true) {
        val save: suspend () -> Unit = {
            downloads.forEach { download -> db.driveLinkDao.insertOrUpdate(download.entity) }
        }
        if (track) {
            repository.saveAndTrack(userId, downloads.map { download -> download.id }, save)
        } else {
            save()
        }
    }

    private fun markOffline(linkId: String) = execute(
        "INSERT INTO LinkOfflineEntity (user_id, share_id, link_id) VALUES ('${userId.id}', '$shareId', '$linkId')"
    )

    private suspend fun markFetched(folderId: String) =
        db.folderMetadataDao.insertOrUpdate(userId, shareId, folderId, 1L)

    private suspend fun fetchedAt(folderId: String) =
        db.folderMetadataDao.get(userId, shareId, folderId)?.lastFetchChildrenTimestamp

    private fun execute(sql: String) = db.openHelper.writableDatabase.execSQL(sql)

    private fun storedLinks() = strings("SELECT id FROM LinkEntity", 0).toSet()

    private fun strings(sql: String, column: Int): List<String> =
        db.openHelper.writableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(column))
            }
        }

    @Test
    fun removingSearchDataForgetsTheDecryptedNames() = runTest {
        nameCache.put(userId, shareId, mapOf("a" to SearchNameCache.Name("fp", "alpha", null)))

        repository.removeSearchData(userId)

        assertEquals(emptySet<String>(), nameCache.get(userId, shareId).keys)
    }
}
