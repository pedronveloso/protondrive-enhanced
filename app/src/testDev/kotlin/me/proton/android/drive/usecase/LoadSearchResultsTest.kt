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

package me.proton.android.drive.usecase

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import me.proton.core.crypto.common.pgp.VerificationStatus
import me.proton.core.domain.arch.DataResult
import me.proton.core.domain.arch.ResponseSource
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.entity.CryptoProperty
import me.proton.core.drive.drivelink.crypto.domain.usecase.GetDecryptedDriveLink
import me.proton.core.drive.drivelink.domain.entity.DriveLink
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.search.domain.entity.SearchMatch
import me.proton.core.drive.search.domain.entity.SearchResult
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import me.proton.core.drive.share.domain.entity.ShareId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoadSearchResultsTest {

    private val shareId = ShareId(UserId("user"), "share")
    private val folders = mutableMapOf<String, DriveLink.Folder>()
    private val files = mutableMapOf<String, DriveLink.File>()

    private val getDecryptedDriveLink = mockk<GetDecryptedDriveLink> {
        every { this@mockk(any<UserId>(), any<FolderId>(), any()) } answers {
            val id = secondArg<FolderId>().id
            folders[id]?.let { folder -> flowOf(DataResult.Success(ResponseSource.Local, folder)) }
                ?: flowOf(DataResult.Error.Local("missing", null))
        }
        every { this@mockk(any<FileId>(), any()) } answers {
            files[firstArg<FileId>().id]?.let { file -> flowOf(DataResult.Success(ResponseSource.Local, file)) }
                ?: flowOf(DataResult.Error.Local("missing", null))
        }
    }
    private val load = LoadSearchResults(getDecryptedDriveLink)
    private val paths: (FolderId) -> String = { id -> if (id.id == "y2024" || id.id == "y2023") "Docs / Taxes" else "" }

    private fun folder(id: String, name: String, parent: String?) {
        folders[id] = mockk<DriveLink.Folder> {
            every { this@mockk.id } returns FolderId(shareId, id)
            every { this@mockk.name } returns name
            every { this@mockk.parentId } returns parent?.let { FolderId(shareId, it) }
            every { cryptoName } returns CryptoProperty.Decrypted(name, VerificationStatus.Success)
        }
    }

    private fun file(id: String, parent: String) {
        files[id] = mockk<DriveLink.File> {
            every { this@mockk.id } returns FileId(shareId, id)
        }
    }

    private fun group(parent: String, vararg ids: String) = SearchResultGroup(
        folderId = FolderId(shareId, parent),
        results = ids.map { id -> SearchResult(FileId(shareId, id), FolderId(shareId, parent), SearchMatch.PREFIX, 0) },
    )

    init {
        folder("root", "", null)
        folder("docs", "Docs", "root")
        folder("taxes", "Taxes", "docs")
        folder("y2024", "2024", "taxes")
        file("a", "y2024")
        file("b", "root")
    }

    @Test
    fun aGroupHasItsFolderAndWhereItIs() = runTest {
        val result = load(listOf(group("y2024", "a")), LoadSearchResults.Cache(), paths)

        val only = result.single()
        assertEquals("2024", only.folder?.name)
        assertEquals("Docs / Taxes", only.path)
        assertEquals(listOf(files.getValue("a")), only.rows)
    }

    @Test
    fun theTopOfMyFilesHasNoFolderAndNoPath() = runTest {
        val result = load(listOf(group("root", "b")), LoadSearchResults.Cache(), paths)

        assertNull(result.single().folder)
        assertEquals("", result.single().path)
    }

    @Test
    fun aFolderAtTheTopHasNoPath() = runTest {
        val result = load(listOf(group("docs", "a")), LoadSearchResults.Cache(), paths)

        assertEquals("Docs", result.single().folder?.name)
        assertEquals("", result.single().path)
    }

    @Test
    fun linksThatCannotBeReadAreLeftOut() = runTest {
        val result = load(listOf(group("y2024", "a", "gone")), LoadSearchResults.Cache(), paths)

        assertEquals(1, result.single().rows.size)
    }

    @Test
    fun aGroupWithoutReadableRowsIsLeftOut() = runTest {
        assertEquals(emptyList<Any>(), load(listOf(group("y2024", "gone")), LoadSearchResults.Cache(), paths))
    }

    @Test
    fun ancestorsAreNotReadToFindWhereAFolderIs() = runTest {
        load(listOf(group("y2024", "a")), LoadSearchResults.Cache(), paths)

        verify(exactly = 0) { getDecryptedDriveLink(any<UserId>(), eq(FolderId(shareId, "docs")), any()) }
    }

    @Test
    fun aCancelledLoadDoesNotBlockTheNextOne() = runTest {
        var stuck = true
        every { getDecryptedDriveLink(any<UserId>(), eq(FolderId(shareId, "y2024")), any()) } answers {
            if (stuck) flow { awaitCancellation() } else flowOf(DataResult.Success(ResponseSource.Local, folders.getValue("y2024")))
        }
        val cache = LoadSearchResults.Cache()

        val first = launch { load(listOf(group("y2024", "a")), cache, paths) }
        runCurrent()
        first.cancelAndJoin()
        stuck = false

        val result = withTimeout(1_000) { load(listOf(group("y2024", "a")), cache, paths) }
        assertEquals("2024", result.single().folder?.name)
    }

    @Test
    fun streamEmitsMoreGroupsAsTheyAreRead() = runTest {
        folder("y2023", "2023", "taxes")
        file("c", "y2023")

        val emitted = load.stream(listOf(group("y2024", "a"), group("y2023", "c")), LoadSearchResults.Cache(), paths).toList()

        assertEquals(2, emitted.maxOf { it.size })
        assertEquals(listOf("2024", "2023"), emitted.last().map { it.folder?.name })
        assertEquals(listOf("Docs / Taxes", "Docs / Taxes"), emitted.last().map { it.path })
    }

    @Test
    fun streamClearsThePreviousResultsWhenNothingIsFound() = runTest {
        val emitted = load.stream(emptyList(), LoadSearchResults.Cache(), paths).toList()

        assertEquals(listOf(emptyList<Any>()), emitted)
    }

    @Test
    fun streamClearsThePreviousResultsWhenNoGroupCanBeRead() = runTest {
        val emitted = load.stream(listOf(group("y2024", "gone")), LoadSearchResults.Cache(), paths).toList()

        assertEquals(listOf(emptyList<Any>()), emitted)
    }

    @Test
    fun aLinkRenamedSinceItWasReadIsReadAgain() = runTest {
        val cache = LoadSearchResults.Cache()
        fun group(version: String) = SearchResultGroup(
            folderId = FolderId(shareId, "y2024"),
            results = listOf(SearchResult(FileId(shareId, "a"), FolderId(shareId, "y2024"), SearchMatch.PREFIX, 0, version)),
        )

        load(listOf(group("v1")), cache, paths)
        load(listOf(group("v1")), cache, paths)
        verify(exactly = 1) { getDecryptedDriveLink(eq(FileId(shareId, "a")), any()) }

        load(listOf(group("v2")), cache, paths)
        verify(exactly = 2) { getDecryptedDriveLink(eq(FileId(shareId, "a")), any()) }
    }

    @Test
    fun aFolderRenamedSinceItWasReadIsReadAgain() = runTest {
        val cache = LoadSearchResults.Cache()
        fun group(version: String) = SearchResultGroup(
            folderId = FolderId(shareId, "y2024"),
            results = listOf(SearchResult(FileId(shareId, "a"), FolderId(shareId, "y2024"), SearchMatch.PREFIX, 0)),
            folderVersion = version,
        )

        load(listOf(group("v1")), cache, paths)
        load(listOf(group("v1")), cache, paths)
        verify(exactly = 1) { getDecryptedDriveLink(any<UserId>(), eq(FolderId(shareId, "y2024")), any()) }

        load(listOf(group("v2")), cache, paths)
        verify(exactly = 2) { getDecryptedDriveLink(any<UserId>(), eq(FolderId(shareId, "y2024")), any()) }
    }
}
