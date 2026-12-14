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

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.proton.android.drive.ui.viewmodel.SearchViewModel
import me.proton.android.drive.ui.viewstate.SearchGroup
import me.proton.core.compose.theme.ProtonDimens
import me.proton.core.compose.theme.ProtonTheme
import me.proton.core.compose.theme.defaultNorm
import me.proton.core.compose.theme.defaultSmallNorm
import me.proton.core.compose.theme.defaultSmallStrongNorm
import me.proton.core.compose.theme.defaultSmallWeak
import me.proton.core.compose.theme.defaultStrongNorm
import me.proton.core.drive.drivelink.domain.entity.DriveLink
import me.proton.core.drive.drivelink.domain.extension.isNameEncrypted
import me.proton.core.drive.files.presentation.component.files.FilesListItem
import me.proton.core.drive.i18n.R as I18N
import me.proton.core.drive.link.domain.entity.FileId
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.presentation.R as CorePresentation

private const val BANNER_TINT = 0.12f

/**
 * Search of file and folder names in My files. Results are grouped by the folder that holds them, each group
 * with the folder's name and place on top, so that files of one folder are read together.
 */
@Composable
fun SearchScreen(
    navigateBack: () -> Unit,
    navigateToFiles: (folderId: FolderId?, folderName: String?) -> Unit,
    navigateToPreview: (fileId: FileId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = hiltViewModel<SearchViewModel>()
    val viewState by viewModel.viewState.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ProtonTheme.colors.backgroundNorm)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SearchField(
            query = viewState.query,
            onQueryChange = viewModel::onQueryChange,
            onBack = navigateBack,
            onSearch = { keyboard?.hide() },
        )
        if (viewState.smartSearch != null) {
            SmartSearchBanner()
        }
        viewState.itemsReadyWhileIndexing?.let { itemsReady ->
            Text(
                text = pluralStringResource(
                    I18N.plurals.search_indexing_banner,
                    itemsReady.toInt(),
                    itemsReady.toInt(),
                ),
                style = ProtonTheme.typography.defaultSmallWeak,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ProtonTheme.colors.backgroundSecondary)
                    .padding(horizontal = ProtonDimens.DefaultSpacing, vertical = ProtonDimens.SmallSpacing),
            )
        }
        when {
            viewState.isLoading && viewState.hasQuery -> Centered { CircularProgressIndicator() }
            !viewState.hasQuery -> Message(I18N.string.search_empty_title, I18N.string.search_empty_description)
            viewState.groups.isEmpty() -> Message(I18N.string.search_no_results_title, I18N.string.search_no_results_description)
            else -> SearchResults(
                groups = viewState.groups,
                onOpen = { link ->
                    when (link) {
                        is DriveLink.Folder -> navigateToFiles(link.id, link.name.takeUnless { link.isNameEncrypted })
                        is DriveLink.File -> navigateToPreview(link.id)
                        else -> Unit
                    }
                },
                onOpenGroup = { group ->
                    navigateToFiles(group.folder?.id, group.folder?.name?.takeUnless { group.folder.isNameEncrypted })
                },
            )
        }
    }
}

@Composable
private fun SmartSearchBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ProtonTheme.colors.brandNorm.copy(alpha = BANNER_TINT))
            .padding(horizontal = ProtonDimens.DefaultSpacing, vertical = ProtonDimens.SmallSpacing),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ProtonDimens.SmallSpacing),
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            // The text says it all
            contentDescription = null,
            tint = ProtonTheme.colors.brandNorm,
            modifier = Modifier.size(ProtonDimens.SmallIconSize),
        )
        Text(
            text = stringResource(I18N.string.search_smart_banner),
            style = ProtonTheme.typography.defaultSmallNorm,
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onSearch: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    // Only when the screen opens: coming back to the results, the keyboard would cover them
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focusRequester.requestFocus()
            focused = true
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(CorePresentation.drawable.ic_arrow_back),
                contentDescription = stringResource(I18N.string.common_back_action),
                tint = ProtonTheme.colors.iconNorm,
            )
        }
        NoPersonalizedLearning {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                singleLine = true,
                placeholder = { Text(stringResource(I18N.string.search_hint), style = ProtonTheme.typography.defaultNorm) },
                textStyle = ProtonTheme.typography.defaultNorm,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                painter = painterResource(CorePresentation.drawable.ic_proton_cross),
                                contentDescription = stringResource(I18N.string.search_clear_action),
                                tint = ProtonTheme.colors.iconWeak,
                            )
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = ProtonTheme.colors.backgroundNorm,
                    unfocusedContainerColor = ProtonTheme.colors.backgroundNorm,
                    focusedIndicatorColor = ProtonTheme.colors.backgroundNorm,
                    unfocusedIndicatorColor = ProtonTheme.colors.backgroundNorm,
                ),
            )
        }
    }
}

@Composable
private fun SearchResults(
    groups: List<SearchGroup>,
    onOpen: (DriveLink) -> Unit,
    onOpenGroup: (SearchGroup) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        groups.forEach { group ->
            item(key = "header-${group.folder?.id?.id ?: "top"}") {
                GroupHeader(group, onClick = { onOpenGroup(group) })
            }
            items(group.rows, key = { link -> "${group.folder?.id?.id}-${link.id.id}" }) { link ->
                FilesListItem(
                    link = link,
                    onClick = onOpen,
                    onLongClick = {},
                    onMoreOptionsClick = {},
                    isMoreOptionsEnabled = false,
                    isClickEnabled = { true },
                    isTextEnabled = { true },
                    onRenderThumbnail = {},
                    modifier = Modifier.padding(start = ProtonDimens.DefaultSpacing),
                )
            }
            item(key = "space-${group.folder?.id?.id ?: "top"}") { Spacer(Modifier.height(ProtonDimens.SmallSpacing)) }
        }
    }
}

@Composable
private fun GroupHeader(group: SearchGroup, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ProtonTheme.colors.backgroundSecondary)
            .clickable(onClick = onClick)
            .padding(horizontal = ProtonDimens.DefaultSpacing, vertical = ProtonDimens.SmallSpacing),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ProtonDimens.SmallSpacing),
    ) {
        Icon(
            painter = painterResource(CorePresentation.drawable.ic_proton_folder_filled),
            contentDescription = null,
            tint = ProtonTheme.colors.iconWeak,
            modifier = Modifier.size(20.dp),
        )
        Column {
            Text(
                text = group.folder?.takeUnless { it.isNameEncrypted }?.name
                    ?: stringResource(I18N.string.search_group_root),
                style = ProtonTheme.typography.defaultSmallStrongNorm,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (group.path.isNotEmpty()) {
                Text(
                    text = group.path,
                    style = ProtonTheme.typography.defaultSmallWeak,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Message(titleResId: Int, descriptionResId: Int) {
    Centered {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(ProtonDimens.LargeSpacing)) {
            Text(stringResource(titleResId), style = ProtonTheme.typography.defaultStrongNorm)
            Spacer(Modifier.height(ProtonDimens.SmallSpacing))
            Text(stringResource(descriptionResId), style = ProtonTheme.typography.defaultSmallWeak)
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/**
 * Asks the keyboard not to learn from what is typed inside [content]: names and queries are private.
 * Turning off auto-correct alone does not do that, the flag has to be set on the editor itself.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NoPersonalizedLearning(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            nextHandler.startInputMethod(
                object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttrs: EditorInfo): InputConnection =
                        request.createInputConnection(outAttrs).also {
                            outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        }
                }
            )
        },
        content = content,
    )
}
