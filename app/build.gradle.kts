/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.application)
	alias(libs.plugins.navic.application.compose)
	alias(libs.plugins.kotlin.serialization)
}

configurations.all {
	// remove material 2
	exclude(group = "org.jetbrains.compose.material", module = "material")
	exclude(group = "androidx.compose.material", module = "material")
	// cache SNAPSHOT dependencies for less time, default 24h
	resolutionStrategy.cacheChangingModulesFor(1, "hours")
}

val isTaskRelease =
	gradle.startParameter.taskNames.any {
		it.contains("release", ignoreCase = true) || it.endsWith("ci", ignoreCase = true)
	}

android {
	namespace = "paige.navic"
	ndkVersion = libs.versions.android.ndk.get()

	buildFeatures {
		resValues = true
		buildConfig = true
	}

	androidResources {
		generateLocaleConfig = true
	}

	lint {
		// TODO: remove lint disable
		// lint false-positives on the widget receivers in :core:widgets (they do extend BroadcastReceiver)
		disable += "Instantiatable"
	}

	defaultConfig {
		applicationId = "paige.navic"
		targetSdk = libs.versions.android.targetSdk.get().toInt()
		versionCode = 61
		versionName = "v1.0.0-beta02"

		buildConfigField("boolean", "CI_BUILD", "false")

		ndk {
			abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a"))
			if (!isTaskRelease) {
				abiFilters.addAll(listOf("x86_64", "x86"))
			}
		}
	}

	signingConfigs {
		create("release") {
			keyAlias = System.getenv("SIGNING_KEY_ALIAS")
			keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
			storeFile = System.getenv("SIGNING_STORE_FILE")?.let(::File)
			storePassword = System.getenv("SIGNING_STORE_PASSWORD")
		}
	}

	buildTypes {
		release {
			optimization.enable = true
			signingConfig = signingConfigs.findByName("release")?.takeIf { it.storeFile != null }
			proguardFiles("proguard-rules.pro")
		}

		debug {
			applicationIdSuffix = ".debug"
			resValue("string", "app_name", "Navic (Dev)")
		}

		create("ci") {
			initWith(getByName("release"))
			applicationIdSuffix = ".ci"
			matchingFallbacks += "release"
			resValue("string", "app_name", "Navic (CI)")
			buildConfigField("boolean", "CI_BUILD", "true")
		}
	}

	defaultConfig {
		fun String?.wrapString(): String = this?.let {
			val escaped = it
				.removeSuffix("\n")
				.replace("\\", "\\\\")
				.replace("\n", "\\n")
				.replace("\"", "\\\"")
			"\"$escaped\""
		} ?: "null"

		fun git(vararg args: String): String? = runCatching {
			providers.exec {
				commandLine("git", *args)
			}.standardOutput.asText.get().takeIf { it.isNotBlank() }
		}.getOrNull()

		val commitHash = git("rev-parse", "HEAD")
		val commitMessage = git("log", "-1", "--pretty=%B")
		val commitAuthor = git("log", "-1", "--pretty=%an")
		val commitBranchName = git("branch", "--show-current")

		buildConfigField("String", "GIT_COMMIT_HASH", commitHash?.wrapString() ?: "\"unknown\"")
		buildConfigField(
			"String",
			"GIT_COMMIT_MESSAGE",
			commitMessage?.wrapString() ?: "\"unknown\""
		)
		buildConfigField("String", "GIT_COMMIT_AUTHOR", commitAuthor?.wrapString() ?: "\"unknown\"")
		buildConfigField(
			"String",
			"GIT_BRANCH_NAME",
			commitBranchName?.wrapString() ?: "\"unknown\""
		)
	}

	flavorDimensions += "version"
	productFlavors {
		create("default") {
			dimension = "version"
			isDefault = true
			buildConfigField("boolean", "FDROID", "false")
			matchingFallbacks += listOf("minimal")
		}
		create("fdroid") {
			dimension = "version"
			description = "removes Discord RPC, Cronet GMS provider and update checker features"
			buildConfigField("boolean", "FDROID", "true")
			matchingFallbacks += listOf("minimal")
		}
	}

	packaging {
		resources {
			excludes += "/okhttp3/**"
			excludes += "/*.properties"
			excludes += "/org/antlr/**"
			excludes += "/com/android/tools/smali/**"
			excludes += "/org/eclipse/jgit/**"
			excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
			excludes += "/org/bouncycastle/**"
			excludes += "/META-INF/{AL2.0,LGPL2.1}"
		}
	}

	dependenciesInfo {
		includeInApk = false
		includeInBundle = false
	}
}

androidComponents {
	beforeVariants(selector().withBuildType("ci")) { variantBuilder ->
		if (variantBuilder.productFlavors.any { it.second == "fdroid" })
			variantBuilder.enable = false
	}
	onVariants { variant ->
		// release .so are stripped by the strip*DebugSymbols task; debug keeps symbols
		if (variant.buildType == "debug") {
			variant.packaging.jniLibs.keepDebugSymbols.add("**/*.so")
		}
		variant.outputs.forEach { output ->
			output.outputFileName = if (variant.flavorName == "fdroid") {
				"Navic.fdroid.apk"
			} else {
				"Navic.apk"
			}
		}
		if (variant.buildType == "release" || variant.buildType == "ci") {
			variant.packaging.resources.excludes.apply {
				add("/**/*.version")
				add("/kotlin-tooling-metadata.json")
				add("/DebugProbesKt.bin")
				add("/**/*.kotlin_builtins")
			}
		}
	}
}

dependencies {
	implementation(project(":core:common"))
	implementation(project(":core:database"))
	implementation(project(":core:designsystem"))
	implementation(project(":core:icons"))
	implementation(project(":core:model"))
	implementation(project(":core:navigation"))
	implementation(project(":core:preferences"))
	implementation(project(":core:server"))
	implementation(project(":core:ui"))
	implementation(project(":core:widgets"))
	implementation(project(":vendor:musikr"))
	implementation(project(":feature:imagemanip"))

	// Compose
	implementation(libs.compose.runtime)
	implementation(libs.compose.foundation)
	implementation(libs.compose.ui)
	implementation(libs.compose.material3)
	implementation(libs.compose.material3.adaptive.nav)
	implementation(libs.compose.material3.windowSize)

	// Androidx
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.lifecycle.viewmodel)
	implementation(libs.androidx.lifecycle.runtime)
	implementation(libs.androidx.lifecycle.process)
	implementation(libs.androidx.datastore.preferences)
	implementation(libs.androidx.animation.graphics)
	implementation(libs.androidx.sqlite.bundled)
	implementation(libs.androidx.room3.runtime)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.androidx.media3.exoplayer)
	implementation(libs.androidx.media3.hls)
	implementation(libs.androidx.media3.session)
	implementation(libs.androidx.media3.datasource.okhttp)
	implementation(libs.androidx.media3.decoder.ffmpeg)
	implementation(libs.androidx.annotation)
	implementation(libs.androidx.recyclerview)
	implementation(libs.androidx.browser)
	implementation(libs.androidx.work.runtime.ktx)

	// Kotlinx
	implementation(libs.kotlinx.datetime)
	implementation(libs.kotlinx.serialization.json)
	implementation(libs.kotlinx.collections.immutable)

	// Networking
	implementation(libs.ktor.client.core)
	implementation(libs.ktor.client.okhttp)
	implementation(libs.ktor.client.contentNegotiation)
	implementation(libs.ktor.serialization.json)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.ktor3)
	implementation(libs.coil.gif)

	// HTTP/3
	"defaultImplementation"(libs.cronet.okhttp)
	"defaultImplementation"(libs.play.services.cronet)

	// Compose 3rd party
	implementation(libs.kmpalette.core)
	implementation(libs.kmpalette.network)
	implementation(libs.materialKolor)
	implementation(libs.composePipette)
	implementation(libs.multiplatformSettings)

	// Paging
	implementation(libs.androidx.paging.common)
	implementation(libs.androidx.paging.compose)
	implementation(libs.androidx.paging.runtime)
	implementation(libs.androidx.room3.paging)

	// Misc
	implementation(libs.koin.core)
	implementation(libs.koin.android)
	implementation(libs.koin.compose)
	implementation(libs.koin.compose.viewmodel)
	implementation(libs.koin.androidx.workmanager)
	implementation(libs.subsonicKotlin)
	implementation(libs.jellyfin.core)
	implementation(libs.jellyfin.model)
	"defaultImplementation"(libs.antisocialcord)
	implementation(libs.kotlinx.coroutines.guava)
	implementation(libs.juniversalchardet)

	// FCast
	implementation(libs.fcast.sender) {
		exclude(group = "net.java.dev.jna")
	}
	implementation(variantOf(libs.jna) { artifactType("aar") })

	testImplementation(libs.junit)
	testImplementation("net.sf.kxml:kxml2:2.3.0")
}
