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

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject

/**
 * Encrypts file names for the index with AES-256-GCM. The ids are authenticated, so an entry copied to
 * another link or user no longer decrypts.
 */
class SearchNameCipher @Inject constructor() {

    private val random = SecureRandom()

    fun encrypt(key: SecretKey, associatedData: String, name: String): ByteArray =
        encrypt(key, associatedData, name.toByteArray(Charsets.UTF_8))

    fun encrypt(key: SecretKey, associatedData: String, content: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        }
        return iv + cipher.doFinal(content)
    }

    fun decrypt(key: SecretKey, associatedData: String, blob: ByteArray): String =
        String(decryptBytes(key, associatedData, blob), Charsets.UTF_8)

    fun decryptBytes(key: SecretKey, associatedData: String, blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob.copyOfRange(0, IV_BYTES)))
            updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        }
        return cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128

        fun associatedData(userId: String, shareId: String, linkId: String) = "$userId/$shareId/$linkId"
    }
}
