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
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.repository.SearchDataRepository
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
}
