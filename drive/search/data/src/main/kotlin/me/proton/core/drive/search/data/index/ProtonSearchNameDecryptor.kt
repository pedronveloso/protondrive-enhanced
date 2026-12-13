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
import me.proton.core.drive.cryptobase.domain.usecase.DecryptText
import me.proton.core.drive.cryptobase.domain.usecase.UnlockKey
import me.proton.core.drive.key.domain.extension.keyHolder
import me.proton.core.drive.key.domain.usecase.GetNodeKey
import me.proton.core.drive.link.domain.entity.FolderId
import me.proton.core.drive.share.domain.entity.ShareId
import javax.inject.Inject

/**
 * Unlocks the parent key once per call, and uses the text decryption directly: the link name use case
 * would verify signatures and fill the name cache the screens rely on, neither of which indexing needs.
 */
class ProtonSearchNameDecryptor @Inject constructor(
    private val getNodeKey: GetNodeKey,
    private val unlockKey: UnlockKey,
    private val decryptText: DecryptText,
) : SearchNameDecryptor {

    override suspend fun decrypt(
        userId: UserId,
        shareId: String,
        parentId: String,
        encryptedNames: List<String>,
    ): List<String?> {
        val failed = encryptedNames.map { null }
        val parentKey = getNodeKey(FolderId(ShareId(userId, shareId), parentId)).getOrNull() ?: return failed
        return unlockKey(parentKey.keyHolder) { unlockedKey ->
            encryptedNames.map { name -> decryptText(unlockedKey, name).getOrNull() }
        }.getOrElse { failed }
    }
}
