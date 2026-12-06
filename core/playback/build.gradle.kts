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
	namespace = "paige.navic.core.playback"
}

dependencies {
	api(project(":core:cast"))
	api(project(":core:data"))
	api(project(":core:database"))
	api(project(":core:model"))
	api(project(":core:stream-cache"))
	implementation(project(":core:common"))
	implementation(project(":core:preferences"))
	implementation(project(":core:server"))

	implementation(libs.androidx.annotation)
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.media3.common)
	implementation(libs.androidx.media3.decoder.ffmpeg)
	implementation(libs.androidx.media3.exoplayer)
	implementation(libs.androidx.media3.session)
	implementation(libs.koin.android)
	implementation(libs.koin.core)
	implementation(libs.kotlinx.coroutines.android)
	implementation(libs.kotlinx.coroutines.core)
	implementation(libs.kotlinx.coroutines.guava)
	implementation(libs.kotlinx.serialization.json)

	testImplementation(libs.junit)
}
