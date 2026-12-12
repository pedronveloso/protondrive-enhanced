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
import me.proton.core.drive.base.data.db.Column.HASH
import me.proton.core.drive.base.data.db.Column.LINK_ID
import me.proton.core.drive.base.data.db.Column.NAME
import me.proton.core.drive.base.data.db.Column.PARENT_ID

/** A link that is missing from the index, or whose indexed name is out of date. */
class PendingLink(
    @ColumnInfo(name = LINK_ID)
    val linkId: String,
    @ColumnInfo(name = PARENT_ID)
    val parentId: String,
    @ColumnInfo(name = NAME)
    val encryptedName: String,
    @ColumnInfo(name = HASH)
    val hash: String,
    /** Failed attempts at indexing this very name. */
    @ColumnInfo(name = "attempts")
    val attempts: Int,
)

/** What the in-memory index needs from a link, with its indexed name when there is one. */
class IndexedLink(
    @ColumnInfo(name = LINK_ID)
    val linkId: String,
    @ColumnInfo(name = PARENT_ID)
    val parentId: String?,
    @ColumnInfo(name = "type")
    val type: Long,
    @ColumnInfo(name = "last_modified")
    val lastModified: Long,
    @ColumnInfo(name = "trashed_time")
    val trashedTime: Long?,
    @ColumnInfo(name = "name_blob")
    val nameBlob: ByteArray?,
)
