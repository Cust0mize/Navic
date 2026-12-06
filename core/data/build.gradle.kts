/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
	alias(libs.plugins.kotlin.serialization)
}

android {
	namespace = "paige.navic.core.data"
}

dependencies {
	api(project(":core:database"))
	api(project(":core:model"))
	api(project(":core:server"))
	api(project(":vendor:musikr"))
	implementation(project(":core:common"))
	implementation(project(":core:preferences"))

	implementation(libs.androidx.annotation)
	implementation(libs.androidx.core.ktx)
	implementation(libs.compose.runtime)
	api(libs.androidx.datastore.preferences)
	api(libs.androidx.paging.common)
	api(libs.kotlinx.coroutines.core)
	implementation(libs.kotlinx.serialization.json)
	implementation(libs.juniversalchardet)
	implementation(libs.ktor.client.core)
	implementation(libs.ktor.client.okhttp)
	api(libs.multiplatformSettings)

	testImplementation(libs.junit)
}
