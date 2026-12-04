/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("UnstableApiUsage")

import androidx.media3.buildlogic.includeMedia3

rootProject.name = "Navic"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
	includeBuild("build-logic")
	includeBuild("vendor/androidx-media/build-logic-settings")
	repositories {
		google {
			mavenContent {
				includeGroupAndSubgroups("androidx")
				includeGroupAndSubgroups("com.android")
				includeGroupAndSubgroups("com.google")
				includeGroupAndSubgroups("org.chromium.net")
			}
		}
		mavenCentral()
		gradlePluginPortal()
	}
}

plugins {
	id("gradlebuild.media3-settings-logic")
}

dependencyResolutionManagement {
	repositories {
		google {
			mavenContent {
				includeGroupAndSubgroups("androidx")
				includeGroupAndSubgroups("com.android")
				includeGroupAndSubgroups("com.google")
				includeGroupAndSubgroups("org.chromium.net")
			}
		}
		maven {
			name = "Central Portal Snapshots"
			url = uri("https://central.sonatype.com/repository/maven-snapshots/")
			content {
				includeGroupAndSubgroups("dev.zt64.subsonic")
			}
		}
		maven {
			name = "Jitpack"
			url = uri("https://jitpack.io")
			content {
				includeGroupAndSubgroups("com.github.Nightdavisao")
				includeGroupAndSubgroups("org.futo.gitlab.videostreaming.fcast-sdk-jitpack")
			}
		}
		mavenCentral()
	}
}

include(
	":app",
	":vendor:musikr",

	// Core
	":core:common",
	":core:database",
	":core:designsystem",
	":core:icons",
	":core:model",
	":core:navigation",
	":core:preferences",
	":core:server",
	":core:ui",
	":core:widgets",

	// Feature
	":feature:imagemanip"
)

project(":vendor:musikr").projectDir = file("vendor/musikr")
includeMedia3(file("vendor/androidx-media"))
includeBuild("vendor/subsonic-kotlin")
