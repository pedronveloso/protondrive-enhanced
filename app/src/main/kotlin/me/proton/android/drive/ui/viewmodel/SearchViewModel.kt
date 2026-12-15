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
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.proton.android.drive.ui.navigation.Screen
import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.android.drive.ui.viewstate.SearchViewState
import me.proton.android.drive.usecase.LoadSearchResults
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.base.presentation.extension.require
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SmartSearchQuery

/** Never logs or keeps the query anywhere but in memory and the saved state of this screen. */
@HiltViewModel
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val fileNameSearch: FileNameSearch,
    searchIndexingManager: SearchIndexingManager,
    private val loadSearchResults: LoadSearchResults,
    private val smartSearchQuery: SmartSearchQuery,
) : ViewModel() {

    private val savedState = savedStateHandle
    private val userId = UserId(savedStateHandle.require(Screen.Search.USER_ID))
    private val query = MutableStateFlow(savedStateHandle.get<String>(KEY_QUERY).orEmpty())
    private val session = MutableStateFlow<SearchSession?>(null)
    private val cache = LoadSearchResults.Cache()
    /** The query whose results are on the screen. */
    private var groupsFor: String? = null
    /** The query whose results are all on the screen. */
    private var completeFor: String? = null
    private var resumed = false
    private val loadingResults = MutableStateFlow(false)
    private val openFailed = MutableStateFlow(false)
    private val status = searchIndexingManager.status(userId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val groups: StateFlow<List<SearchGroup>> = combine(
        query,
        query.debounce(QUERY_DEBOUNCE_MS),
        session,
    ) { text, debouncedText, session -> Triple(text, debouncedText, session) }
        .transformLatest { (text, debouncedText, session) ->
            if (text != debouncedText) return@transformLatest
            if (session == null || text.isBlank()) {
                groupsFor = null
                completeFor = null
                emit(emptyList())
            } else {
                // Results of an unrelated query must not stay while the new ones load; a longer or shorter
                // version of the same text keeps the list steady
                val shown = groupsFor
                if (shown != null && !text.startsWith(shown, ignoreCase = true) && !shown.startsWith(text, ignoreCase = true)) {
                    emit(emptyList())
                }
                groupsFor = text
                // The same words again: only the index or the model changed. The list is then replaced in one
                // step, for the rows on the screen to stay where they are
                val refresh = completeFor == text
                if (!refresh) completeFor = null
                loadingResults.value = true
                // Not a child of this block: a new letter must not wait for a model that is still loading
                val vector = viewModelScope.async { coRunCatching { smartSearchQuery.vector(userId, text) }.getOrNull() }
                try {
                    // Waited for a moment, so that rows do not move as soon as they are shown
                    val quick = withTimeoutOrNull(VECTOR_WAIT_MS) { vector.await() }
                    val path = { folderId: FolderId -> session.path(folderId.id) }
                    val found = withContext(Dispatchers.Default) { session.search(text, quick) }
                    if (refresh) {
                        emit(loadSearchResults(found, cache, path))
                    } else {
                        // Groups show up as they are read, the slowest ones last
                        emitAll(loadSearchResults.stream(found, cache, path))
                    }
                    if (quick == null) {
                        val late = withTimeoutOrNull(LATE_VECTOR_WAIT_MS) { vector.await() }
                        if (late != null && query.value == text) {
                            val ranked = withContext(Dispatchers.Default) { session.search(text, late) }
                            // All at once: the rows are already there
                            val results = loadSearchResults(ranked, cache, path)
                            if (query.value == text) emit(results)
                        }
                    }
                    completeFor = text
                } finally {
                    vector.cancel()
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
        combine(
            loadingResults,
            openFailed,
            smartSearchQuery.backend(userId).onStart { emit(null) },
        ) { loading, failed, backend -> Triple(loading, failed, backend) },
    ) { text, groups, session, status, (loading, failed, backend) ->
        SearchViewState(
            query = text,
            groups = groups,
            isLoading = (session == null && !failed) || (loading && groups.isEmpty()),
            itemsReadyWhileIndexing = status?.takeUnless { it.isComplete }?.itemsIndexed,
            smartSearch = backend,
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
        // Refresh on the first embedding update, then keep the latest pending count during the cooldown.
        smartSearchQuery.readyCount(userId)
            .distinctUntilChanged()
            .drop(1)
            .conflate()
            .onEach {
                loadSession()
                delay(EMBEDDING_REFRESH_INTERVAL_MS)
            }
            .launchIn(viewModelScope)
    }

    /** Coming back to the screen: names may have changed in a folder or file opened from the results. */
    fun onResume() {
        if (resumed) viewModelScope.launch { openIndex() }
        resumed = true
    }

    fun onQueryChange(text: String) {
        query.value = text
        savedState[KEY_QUERY] = text
    }

    private suspend fun openIndex() {
        // Bringing the index up to date can fail (offline): what is already there can still be searched
        coRunCatching { fileNameSearch.index(userId) }
        // Loading a model takes a while: the names are searchable without waiting for it
        viewModelScope.launch { coRunCatching { smartSearchQuery.prepare(userId) } }
        loadSession()
    }

    private suspend fun loadSession() {
        coRunCatching { session.value = fileNameSearch.open(userId) }
            .onSuccess { openFailed.value = false }
            .onFailure { openFailed.value = true }
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val QUERY_DEBOUNCE_MS = 150L
        const val REFRESH_DEBOUNCE_MS = 2_000L
        const val EMBEDDING_REFRESH_INTERVAL_MS = 10_000L
        const val VECTOR_WAIT_MS = 300L
        const val LATE_VECTOR_WAIT_MS = 5_000L
    }
}
