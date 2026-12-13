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

class SearchMatcherTest {

    private fun match(name: String, query: String) =
        SearchMatcher.match(SearchText.normalize(name), SearchText.terms(query))

    @Test
    fun exact() = assertEquals(SearchMatch.EXACT, match("Report", "report"))

    @Test
    fun prefix() = assertEquals(SearchMatch.PREFIX, match("Report 2024.pdf", "rep"))

    @Test
    fun wordStart() = assertEquals(SearchMatch.WORD_START, match("Annual Report.pdf", "rep"))

    @Test
    fun substring() = assertEquals(SearchMatch.SUBSTRING, match("Prepared.pdf", "rep"))

    @Test
    fun everyWordMustMatch() = assertNull(match("Annual Report.pdf", "annual budget"))

    @Test
    fun wordsMatchInAnyOrder() = assertEquals(SearchMatch.WORD_START, match("Annual Report.pdf", "report annual"))

    @Test
    fun weakestWordDecidesTheRank() = assertEquals(SearchMatch.SUBSTRING, match("Annual Prepared.pdf", "annual rep"))

    @Test
    fun accentsAreIgnored() = assertEquals(SearchMatch.PREFIX, match("Résumé.docx", "RESUME"))

    @Test
    fun noMatch() = assertNull(match("Photo.jpg", "report"))
}
