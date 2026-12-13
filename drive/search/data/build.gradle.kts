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

plugins {
    id("com.android.library")
}

android {
    namespace = "me.proton.core.drive.search.data"
}

driveModule(
    hilt = true,
    room = true,
    socialTest = true,
    workManager = true,
) {
    api(project(":drive:base:data"))
    api(project(":drive:link:data"))
    api(project(":drive:search:domain"))

    implementation(libs.androidx.dataStore.preferences)
    implementation(libs.core.presentation)
    // For the model download: a plain client, so that nothing of the Proton account goes with it
    implementation(libs.okhttp)
    implementation(project(":drive:announce-event:domain"))
    implementation(project(":drive:crypto-base:domain"))
    implementation(project(":drive:folder:domain"))
    implementation(project(":drive:key:domain"))
    implementation(project(":drive:share:domain"))
    implementation(project(":drive:worker:data"))

    testImplementation(project(":drive:db-test"))
}
