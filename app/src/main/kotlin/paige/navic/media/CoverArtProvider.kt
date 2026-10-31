/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.media

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.inject
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.runtime.StorageManager
import paige.navic.domain.manager.session.SessionManager
import java.io.File

class CoverArtProvider : ContentProvider() {
	private val storageManager: StorageManager by inject()
	private val sessionManager: SessionManager by inject()
	private val preferenceManager: PreferenceManager by inject()

	override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
		require(mode == "r") { "Cover art is read-only" }
		val coverId = uri.pathSegments.singleOrNull()
			?: error("Invalid cover art URI")
		val file = storageManager.getCoverArtFile(coverId) ?: downloadCoverArt(coverId)
		return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
	}

	private fun downloadCoverArt(coverId: String): File {
		val bytes = runBlocking {
			sessionManager.api.getCoverArt(
				coverId,
				size = preferenceManager.coverArtQuality.value.toString()
			)
		}
		check(storageManager.saveCoverArt(coverId, bytes)) {
			"Could not cache cover art $coverId"
		}
		return requireNotNull(storageManager.getCoverArtFile(coverId))
	}

	override fun onCreate() = true
	override fun getType(uri: Uri) = "image/*"
	override fun query(
		uri: Uri,
		projection: Array<out String>?,
		selection: String?,
		selectionArgs: Array<out String>?,
		sortOrder: String?
	): Cursor? = null
	override fun insert(uri: Uri, values: ContentValues?) = null
	override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
	override fun update(
		uri: Uri,
		values: ContentValues?,
		selection: String?,
		selectionArgs: Array<out String>?
	) = 0
}
