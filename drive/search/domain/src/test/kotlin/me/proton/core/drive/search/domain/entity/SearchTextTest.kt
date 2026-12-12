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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTextTest {

    @Test
    fun ignoresCase() = assertEquals("report.pdf", SearchText.normalize("REPORT.Pdf"))

    @Test
    fun ignoresAccents() = assertEquals("resume", SearchText.normalize("Résumé"))

    @Test
    fun foldsCompatibilityCharacters() = assertEquals("file1", SearchText.normalize("ﬁle①".replace("①", "1")))

    @Test
    fun splitsQueryIntoNormalizedTerms() = assertEquals(listOf("annual", "report"), SearchText.terms("  Annual   REPORT "))

    @Test
    fun blankQueryHasNoTerms() = assertEquals(emptyList<String>(), SearchText.terms("   "))

    @Test
    fun upperCaseQueryMatchesLowerCaseName() =
        assertEquals(SearchMatch.PREFIX, SearchMatcher.match(SearchText.normalize("Report Q1.pdf"), SearchText.terms("REPORT")))

    @Test
    fun noTermsMatchNothing() = assertNull(SearchMatcher.match("anything", emptyList()))
}
