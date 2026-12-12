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

package me.proton.core.drive.search.data.index

import me.proton.core.domain.entity.UserId
import me.proton.core.drive.search.data.crypto.SearchKeyWrapper

/** Not secure, only reversible: tests do not run the Android key store. */
class FakeSearchKeyWrapper : SearchKeyWrapper {
    var broken = false

    override fun wrap(plain: ByteArray) = SearchKeyWrapper.Wrapped(ByteArray(12), plain.reversedArray())

    override fun unwrap(wrapped: SearchKeyWrapper.Wrapped): ByteArray {
        check(!broken) { "key lost" }
        return wrapped.bytes.reversedArray()
    }
}

/** Names are "enc:<name>"; anything else cannot be decrypted. */
class FakeSearchNameDecryptor : SearchNameDecryptor {
    var calls = 0

    override suspend fun decrypt(
        userId: UserId,
        shareId: String,
        parentId: String,
        encryptedNames: List<String>,
    ): List<String?> {
        calls++
        return encryptedNames.map { name -> name.takeIf { it.startsWith("enc:") }?.removePrefix("enc:") }
    }
}
