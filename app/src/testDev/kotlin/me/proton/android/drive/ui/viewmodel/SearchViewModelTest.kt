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
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.android.drive.usecase.LoadSearchResults
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.entity.SearchIndexStatus
import me.proton.core.drive.search.domain.entity.SearchQueryVector
import me.proton.core.drive.search.domain.entity.SearchResultGroup
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SmartSearchQuery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val userId = UserId("user")
    private val status = MutableSharedFlow<SearchIndexStatus>(replay = 1)
    private val searched = mutableListOf<String>()
    private val found = SearchGroup(folder = null, path = "", rows = emptyList())
    private var indexed = 0
    private var opened = 0
    /** The real search returns a new session each time, which ranks the results again. */
    private var freshSessions = false
    private val vectors = mutableListOf<SearchQueryVector?>()
    private var queryVector = CompletableDeferred<SearchQueryVector?>(value = null)
    private val backend = MutableStateFlow<ComputeBackend?>(null)
    private val readyCount = MutableStateFlow(0L)
    private var prepared = 0
    private val smartSearchQuery = object : SmartSearchQuery {
        override fun backend(userId: UserId) = backend
        override fun readyCount(userId: UserId) = readyCount
        override suspend fun prepare(userId: UserId) {
            prepared++
        }
        override suspend fun vector(userId: UserId, query: String) = queryVector.await()
    }

    private val session = object : SearchSession {
        override fun search(query: String, vector: SearchQueryVector?): List<SearchResultGroup> {
            searched += query
            vectors += vector
            return listOf(SearchResultGroup(folderId = null, results = emptyList()))
        }
    }
    private val fileNameSearch = object : FileNameSearch {
        override suspend fun index(userId: UserId): Int = indexed++
        override suspend fun open(userId: UserId): SearchSession {
            opened++
            return if (freshSessions) object : SearchSession by session {} else session
        }
    }
    private val manager = mockk<SearchIndexingManager> {
        coEvery { status(userId) } returns status
    }
    private val loadSearchResults = mockk<LoadSearchResults> {
        every { stream(any(), any(), any()) } returns flowOf(listOf(found))
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(query: String? = null) = SearchViewModel(
        savedStateHandle = SavedStateHandle(
            buildMap {
                put("userId", userId.id)
                query?.let { put("query", it) }
            }
        ),
        fileNameSearch = fileNameSearch,
        searchIndexingManager = manager,
        loadSearchResults = loadSearchResults,
        smartSearchQuery = smartSearchQuery,
    )

    @Test
    fun theIndexIsOpenedWhenTheScreenOpens() = runTest {
        val viewModel = viewModel()

        val state = viewModel.viewState.first { !it.isLoading }

        assertFalse(state.hasQuery)
        assertEquals(emptyList<SearchGroup>(), state.groups)
        assertEquals(1, indexed)
    }

    @Test
    fun aBlankQuerySearchesNothing() = runTest {
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }

        viewModel.onQueryChange("   ")

        assertEquals(emptyList<String>(), searched)
        assertEquals(emptyList<SearchGroup>(), viewModel.viewState.value.groups)
    }

    @Test
    fun aQueryShowsTheGroupsFound() = runTest {
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }

        viewModel.onQueryChange("Report")

        val state = viewModel.viewState.first { it.groups.isNotEmpty() }
        assertEquals(listOf(found), state.groups)
        assertEquals(listOf("Report"), searched.distinct())
    }

    @Test
    fun theQuerySurvivesARecreatedScreen() = runTest {
        val viewModel = viewModel(query = "Taxes")

        assertEquals("Taxes", viewModel.viewState.value.query)
        assertTrue(viewModel.viewState.first { it.groups.isNotEmpty() }.hasQuery)
    }

    @Test
    fun theBannerShowsWhileIndexingAndGoesWhenDone() = runTest {
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        assertNull(viewModel.viewState.value.itemsReadyWhileIndexing)

        status.tryEmit(SearchIndexStatus(itemsIndexed = 42, foldersListed = 1, foldersPending = 3))
        assertEquals(42L, viewModel.viewState.first { it.itemsReadyWhileIndexing != null }.itemsReadyWhileIndexing)

        status.tryEmit(SearchIndexStatus(itemsIndexed = 50, foldersListed = 4, foldersPending = 0))
        assertNull(viewModel.viewState.first { it.itemsReadyWhileIndexing == null }.itemsReadyWhileIndexing)
    }

    @Test
    fun anUnrelatedQueryClearsTheResultsWhileItLoads() = runTest {
        every { loadSearchResults.stream(any(), any(), any()) } returnsMany
            listOf(flowOf(listOf(found)), flow { awaitCancellation() })
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }

        viewModel.onQueryChange("Holiday")

        assertEquals(emptyList<SearchGroup>(), viewModel.viewState.first { it.groups.isEmpty() }.groups)
    }

    @Test
    fun aLongerQueryKeepsTheResultsWhileItLoads() = runTest {
        val loading = CompletableDeferred<Unit>()
        every { loadSearchResults.stream(any(), any(), any()) } returnsMany
            listOf(flowOf(listOf(found)), flow { loading.complete(Unit); awaitCancellation() })
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }

        viewModel.onQueryChange("Report 2024")
        loading.await()

        assertEquals(listOf(found), viewModel.viewState.value.groups)
    }

    @Test
    fun theVectorOfTheQueryIsSearchedWith() = runTest {
        val vector = SearchQueryVector(floatArrayOf(1f), "space", 0f, 1f)
        queryVector = CompletableDeferred(value = vector)
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }

        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }

        assertEquals(listOf<SearchQueryVector?>(vector), vectors.distinct())
        coVerify(exactly = 0) { loadSearchResults.invoke(any(), any(), any()) }
    }

    @Test
    fun aSlowModelShowsNameMatchesFirstThenRanksAgain() = runTest {
        // Matching runs on Default. Use the same real clock for the two model timeouts.
        Dispatchers.setMain(Dispatchers.Default)
        val ranked = SearchGroup(folder = null, path = "ranked", rows = emptyList())
        coEvery { loadSearchResults.invoke(any(), any(), any()) } returns listOf(ranked)
        queryVector = CompletableDeferred()
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }

        viewModel.onQueryChange("Report")
        assertEquals(listOf(found), viewModel.viewState.first { it.groups.isNotEmpty() }.groups)
        val vector = SearchQueryVector(floatArrayOf(1f), "space", 0f, 1f)
        queryVector.complete(vector)

        assertEquals(listOf(ranked), viewModel.viewState.first { it.groups == listOf(ranked) }.groups)
        assertEquals(vector, vectors.last())
    }

    @Test
    fun aTimedOutVectorFinishesAnEmptySearch() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val nameSearchFinished = CompletableDeferred<Unit>()
        every { loadSearchResults.stream(any(), any(), any()) } returns flow {
            emit(emptyList())
            nameSearchFinished.complete(Unit)
        }
        queryVector = CompletableDeferred()
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }

        viewModel.onQueryChange("Report")
        nameSearchFinished.await()
        runCurrent()
        assertTrue(viewModel.viewState.value.isLoading)
        advanceTimeBy(4_999)
        assertTrue(viewModel.viewState.value.isLoading)
        advanceTimeBy(1)
        runCurrent()

        assertFalse(viewModel.viewState.value.isLoading)
        assertTrue(viewModel.viewState.value.groups.isEmpty())
        assertEquals(listOf<SearchQueryVector?>(null), vectors)
    }

    @Test
    fun changingTheQueryCancelsTheLateRerankBeforeTheDebounceEnds() = runTest {
        queryVector = CompletableDeferred()
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }

        val oldVector = queryVector
        viewModel.onQueryChange("Holiday")
        oldVector.complete(SearchQueryVector(floatArrayOf(1f), "old query", 0f, 1f))
        queryVector = CompletableDeferred(value = null)
        advanceTimeBy(151)
        viewModel.viewState.first { it.query == "Holiday" && it.groups.isNotEmpty() && searched.last() == "Holiday" }

        assertEquals(listOf("Report", "Holiday"), searched)
        assertEquals(listOf(null, null), vectors)
    }

    @Test
    fun theHardwareOfSmartSearchIsShown() = runTest {
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        assertNull(viewModel.viewState.value.smartSearch)

        backend.value = ComputeBackend.NPU

        assertEquals(ComputeBackend.NPU, viewModel.viewState.first { it.smartSearch != null }.smartSearch)
        assertEquals(1, prepared)
    }

    @Test
    fun namesTheModelReadWhileTheScreenIsOpenAreLoaded() = runTest {
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        val before = opened

        readyCount.value = 10

        assertEquals(before + 1, opened)
    }

    @Test
    fun embeddingUpdatesRefreshImmediatelyAndOnceMoreWithTheLatestResults() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        freshSessions = true
        val final = SearchGroup(folder = null, path = "final", rows = emptyList())
        fun results() = if (readyCount.value == 30L) listOf(final) else listOf(found)
        every { loadSearchResults.stream(any(), any(), any()) } answers { flowOf(results()) }
        coEvery { loadSearchResults.invoke(any(), any(), any()) } coAnswers { results() }
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        advanceTimeBy(5_000)
        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }
        val before = opened

        readyCount.value = 10
        runCurrent()
        assertEquals(before + 1, opened)
        advanceTimeBy(2_000)
        readyCount.value = 20
        advanceTimeBy(2_000)
        readyCount.value = 30
        advanceTimeBy(5_999)
        assertEquals(before + 1, opened)
        advanceTimeBy(1)
        runCurrent()

        assertEquals(before + 2, opened)
        assertEquals(listOf(final), viewModel.viewState.first { it.groups == listOf(final) }.groups)
    }

    @Test
    fun comingBackReopensTheIndexAndReplacesTheListInOneStep() = runTest {
        val reloaded = CompletableDeferred<Unit>()
        val renamed = SearchGroup(folder = null, path = "renamed", rows = emptyList())
        coEvery { loadSearchResults.invoke(any(), any(), any()) } coAnswers {
            reloaded.complete(Unit)
            listOf(renamed)
        }
        freshSessions = true
        val viewModel = viewModel()
        viewModel.viewState.first { !it.isLoading }
        // The indexing status has the index opened once more shortly after: let that happen first
        advanceTimeBy(5_000)
        // The first time the screen shows, the index was just opened
        viewModel.onResume()
        viewModel.onQueryChange("Report")
        viewModel.viewState.first { it.groups.isNotEmpty() }
        val before = opened

        viewModel.onResume()
        reloaded.await()

        assertEquals(before + 1, opened)
        assertEquals(listOf(renamed), viewModel.viewState.first { it.groups == listOf(renamed) }.groups)
        verify(exactly = 1) { loadSearchResults.stream(any(), any(), any()) }
    }
}

