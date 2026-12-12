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

import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.drivelink.crypto.domain.usecase.GetDecryptedDriveLink
import me.proton.core.drive.drivelink.domain.entity.DriveLink
import me.proton.core.drive.drivelink.domain.extension.isNameEncrypted
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.link.domain.extension.userId
import me.proton.core.drive.search.domain.entity.SearchFolderPath
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import javax.inject.Inject

/** Turns found ids into links with readable names, and says where each group of results is. */
class LoadSearchResults @Inject constructor(
    private val getDecryptedDriveLink: GetDecryptedDriveLink,
) {
    /** Folders already read, so that groups sharing ancestors do not read them twice. */
    class Cache {
        internal val folders = mutableMapOf<FolderId, DriveLink.Folder?>()
    }

    suspend operator fun invoke(groups: List<SearchResultGroup>, cache: Cache): List<SearchGroup> =
        groups.mapNotNull { group ->
            val rows = group.results.mapNotNull { result -> load(result.linkId, cache) }
            if (rows.isEmpty()) return@mapNotNull null
            val folder = group.folderId?.let { folderId -> folder(folderId, cache) }
            // The top folder is not shown as a folder: its group is "My files"
            val isTop = folder == null || folder.parentId == null
            SearchGroup(
                folder = folder.takeUnless { isTop },
                path = if (isTop || folder == null) "" else path(folder, cache),
                rows = rows,
            )
        }

    private suspend fun load(linkId: LinkId, cache: Cache): DriveLink? = when (linkId) {
        is FolderId -> folder(linkId, cache)
        is FileId -> getDecryptedDriveLink(linkId, failOnDecryptionError = false).toResult().getOrNull()
        else -> null
    }

    private suspend fun folder(folderId: FolderId, cache: Cache): DriveLink.Folder? =
        cache.folders.getOrPut(folderId) {
            getDecryptedDriveLink(folderId.userId, folderId, failOnDecryptionError = false).toResult().getOrNull()
        }

    /** Folders above [folder], without the top folder and without [folder] itself. */
    private suspend fun path(folder: DriveLink.Folder, cache: Cache): String {
        val names = mutableListOf<String>()
        var parentId = folder.parentId as? FolderId
        while (parentId != null) {
            val parent = folder(parentId, cache) ?: break
            if (parent.parentId == null) break
            names.add(0, if (parent.isNameEncrypted) UNREADABLE else parent.name)
            parentId = parent.parentId as? FolderId
        }
        return SearchFolderPath.format(names)
    }

    private companion object {
        const val UNREADABLE = "…"
    }
}
