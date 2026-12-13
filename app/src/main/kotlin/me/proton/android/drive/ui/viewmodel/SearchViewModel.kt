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

package me.proton.android.drive.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.proton.android.drive.ui.navigation.Screen
import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.android.drive.ui.viewstate.SearchViewState
import me.proton.android.drive.usecase.LoadSearchResults
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.base.presentation.extension.require
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import javax.inject.Inject

/** Never logs or keeps the query anywhere but in memory and the saved state of this screen. */
@HiltViewModel
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val fileNameSearch: FileNameSearch,
    searchIndexingManager: SearchIndexingManager,
    private val loadSearchResults: LoadSearchResults,
) : ViewModel() {

    private val savedState = savedStateHandle
    private val userId = UserId(savedStateHandle.require(Screen.Search.USER_ID))
    private val query = MutableStateFlow(savedStateHandle.get<String>(KEY_QUERY).orEmpty())
    private val session = MutableStateFlow<SearchSession?>(null)
    private val cache = LoadSearchResults.Cache()
    /** The query whose results are on the screen. */
    private var groupsFor: String? = null
    private val loadingResults = MutableStateFlow(false)
    private val openFailed = MutableStateFlow(false)
    private val status = searchIndexingManager.status(userId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val groups: StateFlow<List<SearchGroup>> = combine(
        query.debounce(QUERY_DEBOUNCE_MS).distinctUntilChanged(),
        session,
    ) { text, session -> text to session }
        .transformLatest { (text, session) ->
            if (session == null || text.isBlank()) {
                groupsFor = null
                emit(emptyList())
            } else {
                // Results of an unrelated query must not stay while the new ones load; a longer or shorter
                // version of the same text keeps the list steady
                val shown = groupsFor
                if (shown != null && !text.startsWith(shown, ignoreCase = true) && !shown.startsWith(text, ignoreCase = true)) {
                    emit(emptyList())
                }
                groupsFor = text
                loadingResults.value = true
                try {
                    val found = withContext(Dispatchers.Default) { session.search(text) }
                    // Groups show up as they are read, the slowest ones last
                    emitAll(loadSearchResults.stream(found, cache) { folderId -> session.path(folderId.id) })
                } finally {
                    loadingResults.value = false
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val viewState: StateFlow<SearchViewState> = combine(
        query,
        groups,
        session,
        status,
        combine(loadingResults, openFailed) { loading, failed -> loading to failed },
    ) { text, groups, session, status, (loading, failed) ->
        SearchViewState(
            query = text,
            groups = groups,
            isLoading = (session == null && !failed) || (loading && groups.isEmpty()),
            itemsReadyWhileIndexing = status?.takeUnless { it.isComplete }?.itemsIndexed,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchViewState(query = query.value))

    init {
        viewModelScope.launch { openIndex() }
        // Names found by the crawl while the screen is open show up without leaving it
        status.map { it?.itemsIndexed }
            .distinctUntilChanged()
            .debounce(REFRESH_DEBOUNCE_MS)
            .onEach { openIndex() }
            .launchIn(viewModelScope)
    }

    fun onQueryChange(text: String) {
        query.value = text
        savedState[KEY_QUERY] = text
    }

    private suspend fun openIndex() {
        // Bringing the index up to date can fail (offline): what is already there can still be searched
        coRunCatching { fileNameSearch.index(userId) }
        coRunCatching { session.value = fileNameSearch.open(userId) }
            .onSuccess { openFailed.value = false }
            .onFailure { openFailed.value = true }
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val QUERY_DEBOUNCE_MS = 150L
        const val REFRESH_DEBOUNCE_MS = 2_000L
    }
}
