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

package me.proton.android.drive.ui.screen

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.ExperimentalCoroutinesApi
import me.proton.android.drive.ui.viewstate.rememberHomeScaffoldState
import me.proton.core.drive.base.presentation.component.ProtonSnackbarHost
import me.proton.core.drive.base.presentation.component.ProtonSnackbarHostState
import me.proton.core.drive.base.presentation.component.ProtonSnackbarType
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.link.domain.entity.LinkId
import me.proton.core.drive.link.selection.domain.entity.SelectionId
import me.proton.core.drive.sorting.domain.entity.Sorting

/**
 * A folder opened from search. It is [FilesScreen] with what the home screen gives it, the top bar and the
 * snackbar, but without home's tabs and side menu: it sits on top of the search results.
 */
@Composable
@ExperimentalAnimationApi
@ExperimentalCoroutinesApi
fun SearchFolderScreen(
    navigateToFiles: (folderId: FolderId, folderName: String?) -> Unit,
    navigateToPreview: (fileId: FileId) -> Unit,
    navigateToSortingDialog: (Sorting) -> Unit,
    navigateToFileOrFolderOptions: (linkId: LinkId) -> Unit,
    navigateToMultipleFileOrFolderOptions: (selectionId: SelectionId) -> Unit,
    navigateToParentFolderOptions: (folderId: FolderId) -> Unit,
    navigateToBlackFriday2026Promo: () -> Unit,
    navigateToUpsellPromo: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val homeScaffoldState = rememberHomeScaffoldState()
    val snackbarHostState = remember(homeScaffoldState.snackbarHostState) {
        ProtonSnackbarHostState(homeScaffoldState.snackbarHostState, ProtonSnackbarType.ERROR)
    }
    Scaffold(
        modifier = modifier.navigationBarsPadding(),
        topBar = {
            Box(modifier = Modifier.statusBarsPadding()) {
                homeScaffoldState.topAppBar.value()
            }
        },
        snackbarHost = { ProtonSnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { contentPadding ->
        Box(modifier = Modifier.padding(contentPadding)) {
            FilesScreen(
                homeScaffoldState = homeScaffoldState,
                navigateToFiles = navigateToFiles,
                navigateToPreview = navigateToPreview,
                navigateToSortingDialog = navigateToSortingDialog,
                navigateToFileOrFolderOptions = navigateToFileOrFolderOptions,
                navigateToMultipleFileOrFolderOptions = navigateToMultipleFileOrFolderOptions,
                navigateToParentFolderOptions = navigateToParentFolderOptions,
                navigateToBlackFriday2026Promo = navigateToBlackFriday2026Promo,
                navigateToUpsellPromo = navigateToUpsellPromo,
                navigateToSearch = {},
                navigateToNotificationPermissionRationale = {},
                navigateBack = navigateBack,
            )
        }
    }
}
