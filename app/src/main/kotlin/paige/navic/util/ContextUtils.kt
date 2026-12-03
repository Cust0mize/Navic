/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util

import android.annotation.SuppressLint
import android.app.LocaleConfig
import android.content.Context
import android.content.Intent
import android.os.Build
import org.xmlpull.v1.XmlPullParser
import paige.navic.MainActivity
import paige.navic.playback.exoplayer.ExoPlaybackService
import java.util.Locale
import kotlin.system.exitProcess

internal fun preferencesFile(context: Context) = "${context.packageName}_preferences"

@SuppressLint("UseKtx", "ApplySharedPref")
fun Context.rebirth() {
	// forcefully commit all the edit writes to disk
	this.getSharedPreferences(
		preferencesFile(this),
		Context.MODE_PRIVATE
	).edit().commit()

	runCatching {
		this.stopService(Intent(this, ExoPlaybackService::class.java))
	}

	val intent = Intent(this, MainActivity::class.java).apply {
		flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
	}
	this.startActivity(intent)
	exitProcess(0)
}

@SuppressLint("DiscouragedApi")
fun Context.getSupportedLocales(): List<Locale> {
	if (Build.VERSION.SDK_INT >= 33) {
		val supportedLocales = this.getSystemService(LocaleConfig::class.java).supportedLocales

		if (supportedLocales != null) {
			return buildList {
				for (i in 0..supportedLocales.size()) {
					add(supportedLocales.get(i))
				}
			}
		}

		return emptyList()
	}

	val resourceId = this.resources.getIdentifier(
		"_generated_res_locale_config",
		"xml",
		this.packageName
	)

	if (resourceId == 0) return emptyList()

	val parser = this.resources.getXml(resourceId)

	return parser.use {
		buildList {
			while (it.next() != XmlPullParser.END_DOCUMENT) {
				if (it.eventType == XmlPullParser.START_TAG &&
					it.name == "locale"
				) {
					it.getAttributeValue(
						"http://schemas.android.com/apk/res/android",
						"name"
					)?.let { tag ->
						add(Locale.forLanguageTag(tag))
					}
				}
			}
		}
	}
}

