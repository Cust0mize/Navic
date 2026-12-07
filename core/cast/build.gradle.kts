/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
}

android {
	namespace = "paige.navic.core.cast"
}

dependencies {
	api(project(":core:data"))
	api(project(":core:stream-cache"))
	implementation(project(":core:common"))
	implementation(project(":core:database"))
	implementation(project(":core:model"))
	implementation(project(":core:preferences"))

	implementation(libs.androidx.annotation)
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.media3.common)
	implementation(libs.androidx.media3.datasource.okhttp)
	implementation(libs.androidx.media3.exoplayer)
	implementation(libs.androidx.media3.decoder.ffmpeg)
	implementation(libs.fcast.sender) {
		exclude(group = "net.java.dev.jna")
	}
	implementation(variantOf(libs.jna) { artifactType("aar") })
	implementation(libs.kotlinx.coroutines.core)
	implementation(libs.eddsa)

	testImplementation(libs.junit)
	testImplementation(libs.kxml2)
}
