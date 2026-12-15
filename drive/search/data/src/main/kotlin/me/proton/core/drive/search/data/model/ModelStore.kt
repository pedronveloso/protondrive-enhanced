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

package me.proton.core.drive.search.data.model

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/**
 * The model files on disk: `<name>.part` while downloading, then `<name>` with `<name>.verified` once its checksum
 * matched. They live where backups and clearing the cache leave them alone.
 */
class ModelStore(
    private val directory: File,
    private val usableSpace: () -> Long = { directory.usableSpace },
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.noBackupFilesDir, DIRECTORY))

    fun file(model: EmbeddingModelFile) = File(directory, model.name)

    fun partFile(model: EmbeddingModelFile) = File(directory, model.name + PART)

    private fun marker(model: EmbeddingModelFile) = File(directory, model.name + VERIFIED)

    fun isInstalled(model: EmbeddingModelFile): Boolean =
        marker(model).let { marker -> marker.isFile && marker.readText() == model.sha256 } &&
            file(model).let { file -> file.isFile && file.length() == model.sizeBytes }

    /** Puts the downloaded file, whose checksum the caller has checked, in place. */
    fun install(model: EmbeddingModelFile): Boolean {
        file(model).delete()
        if (!partFile(model).renameTo(file(model))) return false
        marker(model).writeText(model.sha256)
        return true
    }

    fun delete(model: EmbeddingModelFile) {
        marker(model).delete()
        file(model).delete()
        partFile(model).delete()
    }

    fun deleteAllExcept(model: EmbeddingModelFile) {
        val kept = setOf(file(model), marker(model))
        directory.listFiles().orEmpty().filterNot { file -> file in kept }.forEach { file -> file.delete() }
    }

    fun deleteAll() {
        directory.deleteRecursively()
    }

    fun freeBytes(): Long {
        directory.mkdirs()
        return usableSpace()
    }

    private companion object {
        const val DIRECTORY = "smart_search"
        const val PART = ".part"
        const val VERIFIED = ".verified"
    }
}
