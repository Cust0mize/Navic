/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
}

android {
	namespace = "paige.navic.core.common"
}

dependencies {
	implementation(libs.androidx.annotation)
	implementation(libs.androidx.core.ktx)
	implementation(libs.cronet.okhttp)
	api(libs.ktor.client.core)
	implementation(libs.ktor.client.okhttp)
	implementation(libs.multiplatformSettings)
	testImplementation(libs.junit)
}
