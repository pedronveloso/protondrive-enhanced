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

package me.proton.core.drive.search.data.crypto

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.data.db.SearchDatabase
import me.proton.core.drive.search.data.db.entity.SearchKeyEntity
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject

/**
 * The per-user key that encrypts the index. It is stored wrapped, so it only exists in plain form in
 * memory. When it cannot be unwrapped (key store reset, restored backup) [get] returns null: the index
 * is then useless and must be rebuilt.
 */
class SearchKeyProvider @Inject constructor(
    private val db: SearchDatabase,
    private val wrapper: SearchKeyWrapper,
) {
    private val random = SecureRandom()

    /** The existing key, null when there is none or it cannot be unwrapped. */
    suspend fun get(userId: UserId): SecretKey? =
        db.searchKeyDao.getAll(userId).firstOrNull()?.let { entity ->
            runCatching {
                SecretKeySpec(wrapper.unwrap(SearchKeyWrapper.Wrapped(entity.iv, entity.wrappedKey)), ALGORITHM)
            }.getOrNull()
        }

    suspend fun getOrCreate(userId: UserId): SecretKey = get(userId) ?: create(userId)

    private suspend fun create(userId: UserId): SecretKey {
        val bytes = ByteArray(KEY_BYTES).also(random::nextBytes)
        val wrapped = wrapper.wrap(bytes)
        db.searchKeyDao.insertOrUpdate(SearchKeyEntity(userId, wrapped.bytes, wrapped.iv))
        return SecretKeySpec(bytes, ALGORITHM)
    }

    private companion object {
        const val ALGORITHM = "AES"
        const val KEY_BYTES = 32
    }
}
