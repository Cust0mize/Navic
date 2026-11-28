/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.feature)
	alias(libs.plugins.kotlin.serialization)
}

android {
	namespace = "paige.navic.feature.imagemanip"
}

dependencies {
	implementation(project(":core:common"))
	implementation(project(":core:icons"))

	implementation(libs.compose.runtime)
	implementation(libs.compose.foundation)
	implementation(libs.compose.ui)
	implementation(libs.compose.ui.tooling)
	implementation(libs.compose.ui.tooling.preview)
	implementation(libs.compose.material3)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.koin.core)
	implementation(libs.koin.android)
	implementation(libs.koin.compose)
	implementation(libs.koin.compose.viewmodel)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.ktor3)
}
