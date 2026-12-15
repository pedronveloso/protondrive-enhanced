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
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import me.proton.core.drive.search.domain.embedding.ComputeBackend
import javax.inject.Inject

/**
 * What this device knows about the model. It is written synchronously, so that a crash while the model loads
 * leaves a trace.
 */
class SmartSearchPreferences(
    private val preferences: SharedPreferences,
    private val appVersion: Long,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        preferences = context.getSharedPreferences(NAME, Context.MODE_PRIVATE),
        appVersion = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode,
    )

    /** The backend the installed model was last seen working on. */
    var verifiedBackend: ComputeBackend?
        get() = preferences.getString(VERIFIED, null)
            ?.let { name -> ComputeBackend.entries.firstOrNull { backend -> backend.name == name } }
        set(backend) = edit { putString(VERIFIED, backend?.name) }

    /** The accounts that have smart search on. */
    val users: Set<String> get() = preferences.getStringSet(USERS, null).orEmpty().toSet()

    fun addUser(userId: String) = edit { putStringSet(USERS, users + userId) }

    fun removeUser(userId: String) = edit { putStringSet(USERS, users - userId) }

    /** Failures are forgotten by the next version of the app, which may run what this one could not. */
    fun hasFailed(backend: ComputeBackend): Boolean =
        preferences.getLong(FAILED + backend.name, NEVER) == appVersion

    fun markFailed(backend: ComputeBackend) {
        edit { putLong(FAILED + backend.name, appVersion) }
        if (verifiedBackend == backend) verifiedBackend = null
    }

    /**
     * Notes that [backend] is about to load. A note still there from before means loading it took the app
     * down: false once that happened too often, and the backend is marked as failed.
     */
    fun beginLoad(backend: ComputeBackend): Boolean {
        if (preferences.getString(LOADING, null) == backend.name) {
            val crashes = preferences.getInt(CRASHES + backend.name, 0) + 1
            edit {
                putInt(CRASHES + backend.name, crashes)
                remove(LOADING)
            }
            if (crashes >= MAX_CRASHES) {
                markFailed(backend)
                return false
            }
        }
        edit { putString(LOADING, backend.name) }
        return true
    }

    /** The load ended, whether it worked or threw. */
    fun endLoad() {
        val backend = preferences.getString(LOADING, null) ?: return
        edit {
            remove(LOADING)
            remove(CRASHES + backend)
        }
    }

    /** Forgets everything but the users, for a model that is being removed. */
    fun reset() {
        val kept = users
        edit {
            clear()
            putStringSet(USERS, kept)
        }
    }

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        preferences.edit().apply(block).commit()
    }

    private companion object {
        const val NAME = "smart_search"
        const val VERIFIED = "verified_backend"
        const val USERS = "users"
        const val FAILED = "failed_"
        const val LOADING = "loading_backend"
        const val CRASHES = "crashes_"
        const val NEVER = -1L
        const val MAX_CRASHES = 2
    }
}
