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
import androidx.room.Embedded

data class SearchDiagnosticsCounts(
    @Embedded(prefix = "files_") val files: SearchFileCounts,
    @Embedded(prefix = "folders_") val folders: SearchFolderCounts,
    @Embedded(prefix = "vectors_") val vectors: EmbeddingCounts?,
    val nameBytes: Long,
    val vectorBytes: Long,
    val trackedLinks: Long,
)

data class SearchFileCounts(
    val discovered: Long,
    @ColumnInfo(name = "indexed_count") val indexed: Long,
    val failed: Long,
) {
    val pending: Long get() = discovered - indexed - failed
}

data class SearchFolderCounts(
    val listed: Long,
    val pending: Long,
    val waitingForRetry: Long,
    val rootListed: Boolean,
    val lastSuccessfulUpdate: Long?,
) {
    val discoveryComplete: Boolean get() = rootListed && pending == 0L
}
