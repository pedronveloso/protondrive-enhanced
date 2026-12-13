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

package me.proton.core.drive.search.data.engine

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.extension.toResult
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.index.SearchIndexer
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.domain.entity.SearchSession
import me.proton.core.drive.search.domain.usecase.FileNameSearch
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.share.domain.usecase.GetMainShare
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class FileNameSearchImpl @Inject constructor(
    private val getMainShare: GetMainShare,
    private val indexer: SearchIndexer,
    private val sessionFactory: SearchSessionFactory,
    private val settings: SearchSettings,
    private val engine: EmbeddingEngineHolder,
    private val catalog: EmbeddingModelCatalog,
) : FileNameSearch {

    override suspend fun index(userId: UserId): Int =
        indexer.indexPending(userId, getMainShare(userId).toResult().getOrThrow().id.id)

    override suspend fun open(userId: UserId): SearchSession {
        val space = engine.readyBackend()
            ?.takeIf { settings.smartSearchEnabled(userId).first() }
            ?.let(catalog::vectorSpace)
        return sessionFactory.create(userId, getMainShare(userId).toResult().getOrThrow().id.id, space)
    }
}
