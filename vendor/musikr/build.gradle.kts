/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

plugins {
	alias(libs.plugins.navic.library)
	alias(libs.plugins.ksp)
	id("org.jetbrains.kotlin.plugin.parcelize")
}

android {
	namespace = "org.oxycblt.musikr"
	ndkVersion = libs.versions.android.ndk.get()

	defaultConfig {
		testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
		consumerProguardFiles("consumer-rules.pro")
		externalNativeBuild {
			cmake {
				cppFlags += ""
			}
		}
	}

	buildTypes {
		release {
			isMinifyEnabled = false
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
		}
	}

	externalNativeBuild {
		cmake {
			path = file("src/main/cpp/CMakeLists.txt")
			version = "3.22.1+"
		}
	}

	buildFeatures.buildConfig = true
	lint.targetSdk = libs.versions.android.targetSdk.get().toInt()
	testOptions.targetSdk = libs.versions.android.targetSdk.get().toInt()
}

dependencies {
	implementation(libs.kotlinx.coroutines.core)
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.room.runtime)
	implementation(libs.androidx.room.ktx)
	ksp(libs.androidx.room.compiler)

	testImplementation(libs.junit)
	testImplementation(libs.mockk)
	testImplementation(libs.robolectric)
	testImplementation(libs.androidx.test.core.ktx)
	testImplementation(libs.kotlinx.coroutines.test)
	androidTestImplementation(libs.androidx.test.ext.junit)
	androidTestImplementation(libs.androidx.test.espresso.core)
}

val assembleTaglib = tasks.register<Exec>("assembleTaglib") {
	description = "Build TagLib"
	val jniDir = layout.projectDirectory.dir("src/main/cpp").asFile
	val taglibDir = jniDir.resolve("taglib")
	val packageDir = taglibDir.resolve("pkg")

	inputs.files(
		project.fileTree(taglibDir) {
			exclude("build/**", "pkg/**", ".git", ".git/**")
		},
		jniDir.resolve("build_taglib.sh"),
		jniDir.resolve("android.toolchain.cmake")
	)
	outputs.dir(packageDir)

	outputs.cacheIf { true }

	commandLine(
		jniDir.resolve("build_taglib.sh").absolutePath,
		jniDir.absolutePath,
		androidComponents.sdkComponents.ndkDirectory.get().asFile.absolutePath
	)
}

tasks.matching { it.name == "preDebugBuild" || it.name == "preReleaseBuild" }.configureEach {
	dependsOn(assembleTaglib)
}

tasks.matching { it.name.startsWith("buildCMake") || it.name.startsWith("configureCMake") }.configureEach {
	dependsOn(assembleTaglib)
}

gradle.taskGraph.whenReady {
	if (allTasks.any { it.name == assembleTaglib.name }) {
		gradle.startParameter.isParallelProjectExecutionEnabled = false
	}
}

tasks.named("clean") {
	delete("src/main/cpp/taglib/pkg", "src/main/cpp/taglib/build")
}
