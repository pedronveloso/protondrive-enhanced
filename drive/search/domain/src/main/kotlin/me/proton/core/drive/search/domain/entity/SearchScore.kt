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

/**
 * One number to rank every result by: how its name matches the words, raised by how close it is in meaning.
 * Without a model the closeness is zero and the order is that of the matches. A name found by meaning only
 * can pass a weak match inside a word, never an exact one or a match at the start of the name.
 */
object SearchScore {

    private const val EXACT = 1.0f
    private const val PREFIX = 0.8f
    private const val WORD_START = 0.7f
    private const val SUBSTRING = 0.55f
    private const val MATCH_MEANING = 0.15f
    private const val ONLY_MEANING = 0.65f

    /** [meaning] goes from 0 (unrelated) to 1. */
    fun of(match: SearchMatch, meaning: Float = 0f): Float = when (match) {
        SearchMatch.EXACT -> EXACT + MATCH_MEANING * meaning
        SearchMatch.PREFIX -> PREFIX + MATCH_MEANING * meaning
        SearchMatch.WORD_START -> WORD_START + MATCH_MEANING * meaning
        SearchMatch.SUBSTRING -> SUBSTRING + MATCH_MEANING * meaning
        SearchMatch.RELATED -> ONLY_MEANING * meaning
    }
}
