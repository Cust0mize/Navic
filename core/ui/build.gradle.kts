/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
	alias(libs.plugins.navic.library.compose)
}

android {
	namespace = "paige.navic.core.ui"
}

dependencies {
	implementation(project(":core:common"))
	implementation(project(":core:designsystem"))
	implementation(project(":core:navigation"))
	implementation(project(":core:preferences"))
	implementation(project(":core:server"))
	implementation(project(":core:icons"))

	implementation(libs.compose.runtime)
	implementation(libs.compose.foundation)
	implementation(libs.compose.ui)
	implementation(libs.compose.material3)
	implementation(libs.compose.material3.windowSize)
	implementation(libs.androidx.lifecycle.runtime)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.kotlinx.collections.immutable)
	implementation(libs.coil.compose)
	implementation(libs.koin.core)
	implementation(libs.koin.android)
	implementation(libs.koin.compose)
}
