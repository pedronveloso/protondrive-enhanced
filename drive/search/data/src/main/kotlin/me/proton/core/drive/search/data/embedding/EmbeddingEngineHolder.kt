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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.search.data.model.EmbeddingModelCatalog
import me.proton.core.drive.search.data.model.ModelStore
import me.proton.core.drive.search.data.model.SmartSearchPreferences
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import me.proton.core.drive.search.domain.embedding.TextEmbedder
import me.proton.core.drive.search.domain.embedding.TextEmbedderFactory
import me.proton.core.util.kotlin.CoreLogger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes

/**
 * The one loaded model. It takes a few hundred megabytes, so it is loaded when first needed and closed once
 * nothing has asked for it for a while. Callers take turns, one short piece of work at a time.
 */
@Singleton
class EmbeddingEngineHolder(
    private val factory: TextEmbedderFactory,
    private val catalog: EmbeddingModelCatalog,
    private val store: ModelStore,
    private val preferences: SmartSearchPreferences,
    private val idleScope: CoroutineScope,
    private val dispatcher: CoroutineContext,
) {
    @Inject
    constructor(
        factory: TextEmbedderFactory,
        catalog: EmbeddingModelCatalog,
        store: ModelStore,
        preferences: SmartSearchPreferences,
    ) : this(factory, catalog, store, preferences, CoroutineScope(SupervisorJob() + Dispatchers.Default), Dispatchers.Default)

    private val mutex = Mutex()
    private var embedder: TextEmbedder? = null
    private var loaded: ComputeBackend? = null
    private var idle: Job? = null

    /** Where the model is installed and was seen working, or null when it is not ready. */
    fun readyBackend(): ComputeBackend? = preferences.verifiedBackend
        ?.takeIf { backend -> backend in catalog.supportedBackends && store.isInstalled(catalog.file(backend)) }

    /** Loads [backend] afresh and tries it on a few names. A backend that fails is remembered. */
    suspend fun verify(backend: ComputeBackend): Boolean = mutex.withLock {
        try {
            withContext(dispatcher) {
                load(backend) { model -> model.answersSensibly() } != null
            }
        } finally {
            closeWhenIdle()
        }
    }

    /**
     * Runs [block] with the model and the space of its vectors, or returns null when there is no model that
     * loads.
     */
    suspend fun <T> use(block: (TextEmbedder, String) -> T): T? = mutex.withLock {
        val backend = readyBackend() ?: return null
        // A caller that gives up must not leave the model loaded for ever
        try {
            withContext(dispatcher) {
                val model = embedder?.takeIf { loaded == backend } ?: load(backend)
                model?.let { block(model, catalog.vectorSpace(backend)) }
            }
        } finally {
            closeWhenIdle()
        }
    }

    suspend fun release() = mutex.withLock {
        idle?.cancel()
        close()
    }

    private fun load(backend: ComputeBackend, check: (TextEmbedder) -> Boolean = { true }): TextEmbedder? {
        close()
        if (!preferences.beginLoad(backend)) return null
        val result = runCatching {
            val model = factory.create(store.file(catalog.file(backend)).path, backend)
            val passed = runCatching { check(model) }
            if (passed.getOrDefault(false).not()) {
                model.close()
                passed.getOrThrow()
                error("Self-check failed")
            }
            model
        }
        preferences.endLoad()
        return result
            .onSuccess { model ->
                embedder = model
                loaded = backend
            }
            .onFailure { error ->
                // The class only: the message of an exception may say more than a log should
                CoreLogger.w(LogTag.DEFAULT, "Smart search cannot use $backend: ${error.javaClass.simpleName}")
                preferences.markFailed(backend)
            }
            .getOrNull()
    }

    private fun TextEmbedder.answersSensibly(): Boolean {
        val query = embed(EmbeddingText.query("puppy"))
        val related = embed(EmbeddingText.document("dog_in_the_snow.jpg"))
        val unrelated = embed(EmbeddingText.document("tax_return_2024.pdf"))
        return listOf(query, related, unrelated).all { vector ->
            vector.size == TextEmbedder.DIMENSIONS && abs(dot(vector, vector) - 1f) < NORM_TOLERANCE
        } && dot(query, related) > dot(query, unrelated)
    }

    private fun dot(a: FloatArray, b: FloatArray): Float = a.indices.fold(0f) { sum, i -> sum + a[i] * b[i] }

    private fun closeWhenIdle() {
        idle?.cancel()
        idle = idleScope.launch {
            delay(IDLE)
            mutex.withLock { close() }
        }
    }

    private fun close() {
        embedder?.let { model -> runCatching { model.close() } }
        embedder = null
        loaded = null
    }

    private companion object {
        val IDLE = 1.minutes
        const val NORM_TOLERANCE = 0.01f
    }
}
