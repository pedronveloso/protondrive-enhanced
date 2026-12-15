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

package me.proton.core.drive.search.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.proton.core.drive.search.data.crypto.AndroidKeystoreSearchKeyWrapper
import me.proton.core.drive.search.data.crypto.SearchKeyWrapper
import me.proton.core.drive.search.data.engine.FileNameSearchImpl
import me.proton.core.drive.search.data.index.ProtonSearchNameDecryptor
import me.proton.core.drive.search.data.index.SearchNameDecryptor
import me.proton.core.drive.search.data.repository.SearchDataRepositoryImpl
import me.proton.core.drive.search.data.manager.AnnounceSearchIndexingNotifier
import me.proton.core.drive.search.data.manager.SearchIndexingManagerImpl
import me.proton.core.drive.search.data.manager.SmartSearchIndexImpl
import me.proton.core.drive.search.data.manager.SmartSearchQueryImpl
import me.proton.core.drive.search.data.manager.SmartSearchModelImpl
import me.proton.core.drive.search.data.settings.SearchSettingsImpl
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.usecase.SearchIndexingManager
import me.proton.core.drive.search.domain.usecase.SearchIndexingNotifier
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.repository.SearchDataRepository
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import me.proton.core.drive.search.domain.usecase.SmartSearchQuery
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface SearchBindModule {

    @Binds
    @Singleton
    fun bindsSearchDataRepository(impl: SearchDataRepositoryImpl): SearchDataRepository

    @Binds
    @Singleton
    fun bindsSearchKeyWrapper(impl: AndroidKeystoreSearchKeyWrapper): SearchKeyWrapper

    @Binds
    fun bindsSearchNameDecryptor(impl: ProtonSearchNameDecryptor): SearchNameDecryptor

    @Binds
    fun bindsFileNameSearch(impl: FileNameSearchImpl): FileNameSearch

    @Binds
    fun bindsSearchSettings(impl: SearchSettingsImpl): SearchSettings

    @Binds
    @Singleton
    fun bindsSearchIndexingManager(impl: SearchIndexingManagerImpl): SearchIndexingManager

    @Binds
    @Singleton
    fun bindsSmartSearchModel(impl: SmartSearchModelImpl): SmartSearchModel

    @Binds
    fun bindsSmartSearchIndex(impl: SmartSearchIndexImpl): SmartSearchIndex

    @Binds
    fun bindsSmartSearchQuery(impl: SmartSearchQueryImpl): SmartSearchQuery

    @Binds
    fun bindsSearchIndexingNotifier(impl: AnnounceSearchIndexingNotifier): SearchIndexingNotifier
}
