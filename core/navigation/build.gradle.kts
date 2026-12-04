/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
	alias(libs.plugins.navic.library.compose)
	alias(libs.plugins.kotlin.serialization)
}

android {
	namespace = "paige.navic.core.navigation"
}

dependencies {
	implementation(project(":core:common"))
	implementation(project(":core:icons"))
	implementation(project(":core:model"))

	implementation(libs.compose.runtime)
	implementation(libs.compose.foundation)
	implementation(libs.compose.ui)
	implementation(libs.compose.material3)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.koin.core)
	implementation(libs.koin.android)
	implementation(libs.koin.compose)
}
