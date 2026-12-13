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
    namespace = "me.proton.core.drive.search.data.litert"

    // The NPU libraries are loaded by file from nativeLibraryDir: they have to be extracted on install.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // Compiles models on the phone; the NPU models used here come already compiled
            excludes += "**/libLiteRtCompilerPlugin_Qualcomm.so"
        }
    }
}

driveModule(hilt = true) {
    implementation(project(":drive:search:domain"))

    // LiteRT-LM is built with a newer Kotlin than the app: use the app's Kotlin and coroutines, and keep
    // its types inside this module.
    implementation(libs.litertlm.android) {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
    }
    implementation(libs.litert.npu.runtime.qualcomm)
    implementation(libs.qnn.runtime)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}
