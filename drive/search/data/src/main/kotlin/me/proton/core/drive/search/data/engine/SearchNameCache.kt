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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.proton.core.domain.entity.UserId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Decrypted names of the index, kept in memory so that opening the index again only decrypts what changed.
 * A name is kept with the fingerprint of the entry it came from, so it is never used for another name.
 * The cache is emptied after a period without use, and when the index is removed.
 */
@Singleton
class SearchNameCache @Inject constructor() {

    /** What is known about one indexed link. */
    class Name(val fingerprint: String, val normalized: String, val folderName: String?)

    /** The vector of an indexed name, with the fingerprint it was stored under. */
    class Vector(val fingerprint: String, val values: ByteArray)

    private class Snapshot(val shareId: String, val names: Map<String, Name>, val vectors: Map<String, Vector>)

    private val snapshots = ConcurrentHashMap<UserId, Snapshot>()
    private val expiry = ConcurrentHashMap<UserId, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The names known for the share, by link id. */
    fun get(userId: UserId, shareId: String): Map<String, Name> =
        snapshots[userId]?.takeIf { snapshot -> snapshot.shareId == shareId }?.names.orEmpty()

    /** The vectors known for the share, by link id. */
    fun vectors(userId: UserId, shareId: String): Map<String, Vector> =
        snapshots[userId]?.takeIf { snapshot -> snapshot.shareId == shareId }?.vectors.orEmpty()

    /** Replaces what is cached for the user by [known] (only the links still in the index). */
    fun put(
        userId: UserId,
        shareId: String,
        known: Map<String, Name>,
        idle: Duration = IDLE,
        vectors: Map<String, Vector> = emptyMap(),
    ) {
        snapshots[userId] = Snapshot(shareId, known, vectors)
        expiry.put(userId, scope.launch {
            delay(idle)
            clear(userId)
        })?.cancel()
    }

    fun clear(userId: UserId) {
        expiry.remove(userId)?.cancel()
        snapshots.remove(userId)
    }

    private companion object {
        val IDLE = 5.minutes
    }
}
