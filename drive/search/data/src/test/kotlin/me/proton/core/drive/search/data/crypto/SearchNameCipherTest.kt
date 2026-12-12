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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.spec.SecretKeySpec

class SearchNameCipherTest {

    private val cipher = SearchNameCipher()
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val data = SearchNameCipher.associatedData("user", "share", "link")

    @Test
    fun roundTrip() = assertEquals("Résumé 2024.pdf", cipher.decrypt(key, data, cipher.encrypt(key, data, "Résumé 2024.pdf")))

    @Test
    fun blobDoesNotContainTheName() {
        val blob = cipher.encrypt(key, data, "secret-name.pdf")

        assertFalse(String(blob).contains("secret-name"))
    }

    @Test
    fun sameNameEncryptsDifferentlyEachTime() =
        assertFalse(cipher.encrypt(key, data, "a").contentEquals(cipher.encrypt(key, data, "a")))

    @Test
    fun anEntryCopiedToAnotherLinkDoesNotDecrypt() {
        val blob = cipher.encrypt(key, data, "a")

        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(key, SearchNameCipher.associatedData("user", "share", "other"), blob)
        }
    }

    @Test
    fun anotherKeyDoesNotDecrypt() {
        val blob = cipher.encrypt(key, data, "a")

        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(SecretKeySpec(ByteArray(32) { 1 }, "AES"), data, blob)
        }
    }
}
