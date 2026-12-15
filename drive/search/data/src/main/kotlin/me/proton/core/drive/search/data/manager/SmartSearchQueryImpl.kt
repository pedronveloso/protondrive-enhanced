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

package me.proton.core.drive.search.data.manager

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.search.data.embedding.EmbeddingEngineHolder
import me.proton.core.drive.search.data.embedding.EmbeddingText
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.entity.SearchQueryVector
import me.proton.core.drive.search.domain.entity.SmartSearchModelState
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.drive.search.domain.usecase.SmartSearchIndex
import me.proton.core.drive.search.domain.usecase.SmartSearchModel
import me.proton.core.drive.search.domain.usecase.SmartSearchQuery
import me.proton.core.util.kotlin.CoreLogger
import javax.inject.Inject

class SmartSearchQueryImpl @Inject constructor(
    private val settings: SearchSettings,
    private val model: SmartSearchModel,
    private val index: SmartSearchIndex,
    private val engine: EmbeddingEngineHolder,
    private val catalog: EmbeddingModelCatalog,
) : SmartSearchQuery {

    override fun backend(userId: UserId): Flow<ComputeBackend?> =
        combine(settings.smartSearchEnabled(userId), model.state) { enabled, state ->
            (state as? SmartSearchModelState.Ready)?.backend?.takeIf { enabled }
        }.distinctUntilChanged()

    override fun readyCount(userId: UserId): Flow<Long> =
        index.progress(userId).map { progress -> progress.ready }.distinctUntilChanged()

    override suspend fun prepare(userId: UserId) {
        if (!settings.smartSearchEnabled(userId).first()) return
        model.ensureInstalled(userId)
        index.update(userId)
        // Loading takes seconds on some hardware: start before the first letter is typed
        engine.use { _, _ -> }
    }

    override suspend fun vector(userId: UserId, query: String): SearchQueryVector? {
        if (!settings.smartSearchEnabled(userId).first()) return null
        return coRunCatching {
            engine.use { embedder, space ->
                val range = catalog.similarityRange(space)
                SearchQueryVector(
                    values = embedder.embed(EmbeddingText.query(query.trim())),
                    space = space,
                    floor = range.start,
                    ceiling = range.endInclusive,
                )
            }
        }.onFailure { error ->
            // The class only: the message of an exception may say more than a log should
            CoreLogger.w(LogTag.DEFAULT, "Smart search cannot read a query: ${error.javaClass.simpleName}")
        }.getOrNull()
    }
}
