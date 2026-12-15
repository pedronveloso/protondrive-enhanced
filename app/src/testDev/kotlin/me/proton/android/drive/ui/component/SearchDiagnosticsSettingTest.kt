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

package me.proton.android.drive.ui.component

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import me.proton.android.drive.usecase.SearchDiagnostics
import me.proton.android.drive.usecase.SearchWork
import me.proton.core.drive.base.presentation.theme.DriveTheme
import me.proton.core.drive.search.data.db.entity.SearchFileCounts
import me.proton.core.drive.search.data.db.entity.SearchFolderCounts
import me.proton.core.drive.search.data.db.entity.SearchDiagnosticsCounts
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SearchDiagnosticsSettingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun collectsOnlyWhileTheSheetIsOpen() {
        var collecting = false
        val snapshots = flow {
            collecting = true
            try {
                emit(Result.success(snapshot))
                awaitCancellation()
            } finally {
                collecting = false
            }
        }
        compose.setContent {
            DriveTheme(isDark = false) {
                SearchDiagnosticsSetting(snapshots, searchAvailable = true)
            }
        }

        compose.runOnIdle { assertFalse(collecting) }
        compose.onNodeWithText("Search diagnostics").performClick()

        compose.onNodeWithText("Unknown until crawl completes").assertExists()
        compose.runOnIdle { assertTrue(collecting) }
        compose.onNodeWithText("Close", ignoreCase = true).performScrollTo().performClick()

        compose.runOnIdle { assertFalse(collecting) }
        compose.onNodeWithText("Unknown until crawl completes").assertDoesNotExist()
    }

    private val snapshot = SearchDiagnostics(
        searchEnabled = true,
        wifiOnly = false,
        smartSearchEnabled = false,
        crawl = SearchWork(null, 0),
        embedding = SearchWork(null, 0),
        model = SmartSearchModelState.NotInstalled,
        index = SearchDiagnosticsCounts(
            files = SearchFileCounts(discovered = 12L, indexed = 10L, failed = 0L),
            folders = SearchFolderCounts(
                listed = 1L, pending = 1L, waitingForRetry = 0L, rootListed = true, lastSuccessfulUpdate = null,
            ),
            vectors = null,
            nameBytes = 4096L,
            vectorBytes = 0L,
            trackedLinks = 12L,
        ),
        databaseBytes = 8192L,
    )
}
