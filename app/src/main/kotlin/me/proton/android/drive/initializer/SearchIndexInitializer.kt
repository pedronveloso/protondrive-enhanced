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

package me.proton.android.drive.initializer

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.startup.Initializer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import me.proton.core.accountmanager.domain.AccountManager
import me.proton.core.accountmanager.presentation.observe
import me.proton.core.accountmanager.presentation.onAccountReady
import me.proton.core.accountmanager.presentation.onAccountRemoved
import me.proton.core.drive.base.domain.coroutines.UserSupervisorIOScopes
import me.proton.core.drive.base.domain.log.LogTag
import me.proton.core.drive.base.domain.util.coRunCatching
import me.proton.core.drive.feature.flag.domain.entity.FeatureFlag
import me.proton.core.drive.feature.flag.domain.entity.FeatureFlagId.Companion.driveAndroidFileNameSearch
import me.proton.core.drive.feature.flag.domain.usecase.GetFeatureFlagFlow
import me.proton.core.drive.search.domain.usecase.ApplySearchIndexingState
import me.proton.core.drive.search.domain.usecase.SearchSettings
import me.proton.core.presentation.app.AppLifecycleProvider
import me.proton.core.util.kotlin.CoreLogger

/**
 * Keeps file name indexing in line with the feature flag and the user's setting. Indexing starts when both are
 * on. It is stopped, and what it stored removed, when the flag is explicitly off or the user turned search off;
 * a flag that is not known yet changes nothing.
 */
@Suppress("unused")
class SearchIndexInitializer : Initializer<Unit> {

    private val scopes = UserSupervisorIOScopes(LogTag.DEFAULT)

    override fun create(context: Context) {
        with(
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                SearchIndexInitializerEntryPoint::class.java
            )
        ) {
            accountManager.observe(appLifecycleProvider.lifecycle, Lifecycle.State.CREATED)
                .onAccountReady { account ->
                    val userId = account.userId
                    var previous: Settings? = null
                    combine(
                        getFeatureFlagFlow(driveAndroidFileNameSearch(userId)).map { flag -> flag.state },
                        searchSettings.enabled(userId),
                        searchSettings.wifiOnly(userId),
                        searchSettings.smartSearchEnabled(userId),
                        ::Settings,
                    )
                        .distinctUntilChanged()
                        .onEach { current ->
                            val (flag, enabled, wifiOnly, smartEnabled) = current
                            coRunCatching {
                                val flagOn = when (flag) {
                                    FeatureFlag.State.ENABLED -> true
                                    FeatureFlag.State.DISABLED -> false
                                    FeatureFlag.State.NOT_FOUND -> null
                                }
                                applySearchIndexingState(
                                    userId = userId,
                                    flagOn = flagOn,
                                    enabled = enabled,
                                    wifiOnly = wifiOnly,
                                    previousWifiOnly = previous?.wifiOnly,
                                    smartEnabled = smartEnabled,
                                )
                            }.onFailure { error ->
                                // The class only: the message of an exception may say more than a log should
                                CoreLogger.w(
                                    LogTag.DEFAULT,
                                    "Failed to update search indexing: ${error.javaClass.simpleName}",
                                )
                            }
                            previous = current
                        }
                        .launchIn(scopes[userId])
                }
                .onAccountRemoved { account ->
                    scopes.remove(account.userId)
                }
        }
    }

    private data class Settings(
        val flag: FeatureFlag.State,
        val enabled: Boolean,
        val wifiOnly: Boolean,
        val smartEnabled: Boolean,
    )

    override fun dependencies(): List<Class<out Initializer<*>>> = listOf(
        AccountStateHandlerInitializer::class.java,
        WorkManagerInitializer::class.java,
        LoggerInitializer::class.java,
    )

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SearchIndexInitializerEntryPoint {
        val accountManager: AccountManager
        val appLifecycleProvider: AppLifecycleProvider
        val getFeatureFlagFlow: GetFeatureFlagFlow
        val searchSettings: SearchSettings
        val applySearchIndexingState: ApplySearchIndexingState
    }
}
