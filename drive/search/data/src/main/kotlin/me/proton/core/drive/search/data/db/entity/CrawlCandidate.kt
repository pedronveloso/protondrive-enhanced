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

package me.proton.core.drive.search.data.db.entity

import androidx.room.ColumnInfo

class CrawlCandidate(
    @ColumnInfo(name = "folder_id")
    val folderId: String,
    @ColumnInfo(name = "next_page")
    val nextPage: Int,
    @ColumnInfo(name = "attempts")
    val attempts: Int,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "last_successful_update")
    val lastSuccessfulUpdate: Long?,
)

class StatusCounts(
    @ColumnInfo(name = "items_indexed")
    val itemsIndexed: Long,
    @ColumnInfo(name = "folders_listed")
    val foldersListed: Long,
    @ColumnInfo(name = "folders_pending")
    val foldersPending: Long,
)
