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

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.share.domain.entity.ShareId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultGrouperTest {

    private val shareId = ShareId(UserId("user"), "share")

    private fun folder(id: String) = FolderId(shareId, id)

    private fun result(id: String, parent: String?, match: SearchMatch, modified: Long = 0) =
        SearchResult(FileId(shareId, id), parent?.let(::folder), match, modified)

    @Test
    fun filesOfTheSameFolderShareAGroup() {
        val groups = SearchResultGrouper.group(
            listOf(
                result("a1", "A", SearchMatch.PREFIX),
                result("b1", "B", SearchMatch.PREFIX),
                result("a2", "A", SearchMatch.SUBSTRING),
            )
        )

        assertEquals(listOf("A", "B"), groups.map { it.folderId?.id })
        assertEquals(listOf("a1", "a2"), groups.first().results.map { it.linkId.id })
    }

    @Test
    fun groupsFollowTheirBestRow() {
        val groups = SearchResultGrouper.group(
            listOf(
                result("a1", "A", SearchMatch.SUBSTRING),
                result("b1", "B", SearchMatch.EXACT),
            )
        )

        assertEquals(listOf("B", "A"), groups.map { it.folderId?.id })
    }

    @Test
    fun morerecentWinsAmongEqualMatches() {
        val groups = SearchResultGrouper.group(
            listOf(
                result("old", "A", SearchMatch.PREFIX, modified = 1),
                result("new", "A", SearchMatch.PREFIX, modified = 2),
            )
        )

        assertEquals(listOf("new", "old"), groups.single().results.map { it.linkId.id })
    }

    @Test
    fun keepsOnlyTheBestResults() {
        val results = (1..5).map { index -> result("f$index", "A", SearchMatch.PREFIX, modified = index.toLong()) }

        val groups = SearchResultGrouper.group(results, limit = 2)

        assertEquals(listOf("f5", "f4"), groups.single().results.map { it.linkId.id })
    }

    @Test
    fun rootResultsFormTheirOwnGroup() {
        val groups = SearchResultGrouper.group(listOf(result("r", null, SearchMatch.EXACT)))

        assertEquals(listOf(null), groups.map { it.folderId })
    }

    @Test
    fun `without a model the score keeps the order of the matches`() {
        val matches = SearchMatch.entries.filterNot { it == SearchMatch.RELATED }

        val scores = matches.map { match -> SearchScore.of(match) }

        assertEquals(scores.sortedDescending(), scores)
        assertEquals(scores.distinct(), scores)
    }

    @Test
    fun `meaning alone never passes an exact or prefix match`() {
        val best = SearchScore.of(SearchMatch.RELATED, meaning = 1f)

        assertTrue(best < SearchScore.of(SearchMatch.PREFIX))
        assertTrue(best > SearchScore.of(SearchMatch.SUBSTRING))
    }
}

