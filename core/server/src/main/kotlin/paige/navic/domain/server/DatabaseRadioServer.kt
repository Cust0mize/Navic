/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server

import paige.navic.database.dao.RadioDao
import paige.navic.database.entity.RadioEntity
import paige.navic.domain.model.DomainRadio
import java.util.UUID

class DatabaseRadioServer(
	private val radioDao: RadioDao
) : RadioServer {
	override suspend fun getRadioStations(): List<DomainRadio> {
		return radioDao.getAllRadios().map { entity ->
			DomainRadio(
				id = entity.radioId,
				name = entity.name,
				streamUrl = entity.streamUrl,
				homepageUrl = entity.homepageUrl,
				coverArtId = entity.coverArtId
			)
		}
	}

	override suspend fun createRadioStation(
		name: String,
		streamUrl: String,
		homepageUrl: String?
	) {
		val entity = RadioEntity(
			radioId = "radio_${UUID.randomUUID()}",
			coverArtId = null,
			name = name,
			streamUrl = streamUrl,
			homepageUrl = homepageUrl
		)
		radioDao.insertRadios(listOf(entity))
	}

	override suspend fun updateRadioStation(
		id: String,
		name: String,
		streamUrl: String,
		homepageUrl: String?
	) {
		val entity = RadioEntity(
			radioId = id,
			coverArtId = null,
			name = name,
			streamUrl = streamUrl,
			homepageUrl = homepageUrl
		)
		radioDao.insertRadios(listOf(entity))
	}

	override suspend fun deleteRadioStation(id: String) {
		radioDao.deleteRadio(id)
	}
}
