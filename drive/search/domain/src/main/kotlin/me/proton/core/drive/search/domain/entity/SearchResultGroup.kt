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

package me.proton.core.drive.search.domain.entity

import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId

data class SearchResult(
    val linkId: LinkId,
    /** Null for a link directly under no known folder (a root). */
    val parentId: FolderId?,
    val match: SearchMatch,
    /** Higher is more recent. */
    val modified: Long,
    /** Changes when the link is renamed, moved or modified: what was read for another version is out of date. */
    val version: String = "",
    /** What results are ranked by, higher first: see [SearchScore]. */
    val score: Float = SearchScore.of(match),
)

data class SearchResultGroup(
    val folderId: FolderId?,
    val results: List<SearchResult>,
    /** The [SearchResult.version] of the folder itself, empty when it is not known. */
    val folderVersion: String = "",
)

object SearchResultGrouper {

    private val ranking = compareBy<SearchResult>({ -it.score }, { -it.modified })

    /**
     * Keeps the best [limit] results and groups them by containing folder. Rows inside a group, and the
     * groups themselves (by their best row), follow the ranking.
     */
    fun group(results: List<SearchResult>, limit: Int = DEFAULT_LIMIT): List<SearchResultGroup> =
        results.sortedWith(ranking)
            .take(limit)
            .groupBy { result -> result.parentId }
            .map { (folderId, rows) -> SearchResultGroup(folderId, rows) }
            .sortedWith(compareBy({ -it.results.first().score }, { -it.results.first().modified }))

    const val DEFAULT_LIMIT = 100
}
