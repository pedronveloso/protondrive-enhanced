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

/** How well a name matches a query: lower ordinal is a better match. */
enum class SearchMatch {
    EXACT,
    PREFIX,
    WORD_START,
    SUBSTRING,
    /** The words are not in the name, which is close to them in meaning. */
    RELATED,
}

object SearchMatcher {

    private val wordSeparators = charArrayOf(' ', '.', '-', '_', '(', ')', '[', ']', ',')

    /**
     * Returns null unless every term is found in [normalizedName]; otherwise the weakest match among
     * the terms, so a name only ranks high when all words are found well.
     */
    fun match(normalizedName: String, terms: List<String>): SearchMatch? {
        if (terms.isEmpty()) return null
        val matches = terms.map { term -> matchTerm(normalizedName, term) ?: return null }
        val joined = terms.joinToString(" ")
        return if (normalizedName == joined) SearchMatch.EXACT else matches.maxBy { it.ordinal }
    }

    private fun matchTerm(name: String, term: String): SearchMatch? {
        val index = name.indexOf(term)
        return when {
            index < 0 -> null
            index == 0 -> SearchMatch.PREFIX
            name[index - 1] in wordSeparators -> SearchMatch.WORD_START
            else -> SearchMatch.SUBSTRING
        }
    }
}
