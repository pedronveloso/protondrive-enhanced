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

package me.proton.core.drive.search.data.embedding

import android.database.sqlite.SQLiteConstraintException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.proton.core.domain.entity.UserId
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.search.data.crypto.SearchKeyProvider
import me.proton.core.drive.search.data.crypto.SearchNameCipher
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.dao.SearchEmbeddingDao
import me.proton.core.drive.search.data.db.entity.IndexedName
import me.proton.core.drive.search.data.db.entity.SearchEmbeddingEntity
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.util.kotlin.CoreLogger
import javax.crypto.SecretKey
import javax.inject.Inject

/** Gives every indexed name a vector. It works from the names already in the index: nothing is fetched. */
class SearchEmbeddingIndexer @Inject constructor(
    private val db: SearchDatabase,
    private val keyProvider: SearchKeyProvider,
    private val cipher: SearchNameCipher,
    private val engine: EmbeddingEngineHolder,
    private val catalog: EmbeddingModelCatalog,
) {
    enum class Outcome {
        FINISHED,
        /** [canContinue] said to stop */
        INTERRUPTED,
        /** The model cannot be used, or fails on name after name */
        FAILED,
    }

    suspend fun embedPending(
        userId: UserId,
        shareId: String,
        canContinue: () -> Boolean,
    ): Outcome = withContext(Dispatchers.Default) {
        val key = keyProvider.get(userId) ?: return@withContext Outcome.FINISHED
        val space = engine.readyBackend()?.let(catalog::vectorSpace) ?: return@withContext Outcome.FAILED
        // Names can be indexed while this runs: go round again until a pass finds nothing to do
        do {
            var written = 0
            var after = ""
            var failures = 0
            while (true) {
                val batch = db.searchEmbeddingDao.getPending(userId, shareId, space, after, BATCH_SIZE)
                if (batch.isEmpty()) break
                after = batch.last().linkId
                val entities = mutableListOf<SearchEmbeddingEntity>()
                for (name in batch) {
                    if (!canContinue()) {
                        save(entities)
                        return@withContext Outcome.INTERRUPTED
                    }
                    val entity = embed(userId, shareId, space, key, name)
                    if (entity == null) failures++ else failures = 0
                    entity?.let(entities::add)
                    if (failures >= MAX_FAILURES) {
                        save(entities)
                        return@withContext Outcome.FAILED
                    }
                }
                written += save(entities)
            }
        } while (written > 0)
        Outcome.FINISHED
    }

    private suspend fun embed(
        userId: UserId,
        shareId: String,
        space: String,
        key: SecretKey,
        indexed: IndexedName,
    ): SearchEmbeddingEntity? = coRunCatching {
        val associatedData = SearchNameCipher.associatedData(userId.id, shareId, indexed.linkId)
        val name = cipher.decrypt(key, associatedData, indexed.nameBlob)
        // The model is taken for one name at a time, so that a search never waits long for it
        val vector = checkNotNull(
            engine.use { model, modelSpace ->
                check(modelSpace == space) { "The model changed" }
                model.embed(EmbeddingText.document(name))
            }
        ) { "No model" }
        SearchEmbeddingEntity(
            userId = userId,
            shareId = shareId,
            linkId = indexed.linkId,
            fingerprint = SearchEmbeddingDao.fingerprint(space, indexed.fingerprint),
            vectorBlob = cipher.encrypt(key, vectorData(associatedData), SearchVector.quantize(vector)),
        )
    }.onFailure { error ->
        // The class only: the message of an exception may say more than a log should
        CoreLogger.w(LogTag.DEFAULT, "Smart search cannot read a name: ${error.javaClass.simpleName}")
    }.getOrNull()

    /** A link deleted since it was read would break a whole batch: skip such entries one by one. */
    private suspend fun save(entities: List<SearchEmbeddingEntity>): Int = try {
        db.searchEmbeddingDao.insertOrUpdate(*entities.toTypedArray())
        entities.size
    } catch (_: SQLiteConstraintException) {
        entities.count { entity -> coRunCatching { db.searchEmbeddingDao.insertOrUpdate(entity) }.isSuccess }
    }

    companion object {
        /** Small, so that little is lost when the run is stopped */
        const val BATCH_SIZE = 32
        const val MAX_FAILURES = 5

        /** Keeps an encrypted vector from being read where the encrypted name belongs, and the reverse. */
        fun vectorData(associatedData: String) = "$associatedData/vector"
    }
}
