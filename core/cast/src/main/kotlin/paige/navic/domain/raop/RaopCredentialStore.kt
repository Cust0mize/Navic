/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class RaopCredentialStore(context: Context) {
	private val preferences =
		context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	fun contains(receiverId: String): Boolean = get(receiverId) != null

	fun get(receiverId: String): String? {
		val value = preferences.getString(preferenceKey(receiverId), null) ?: return null
		return try {
			RaopCredentialCodec.decrypt(key(), receiverId, value)
		} catch (_: AEADBadTagException) {
			remove(receiverId)
			null
		} catch (_: IllegalArgumentException) {
			remove(receiverId)
			null
		} catch (_: GeneralSecurityException) {
			null
		}
	}

	fun put(receiverId: String, password: String) {
		require(receiverId.isNotBlank())
		require(password.isNotEmpty() && password.length <= MAX_PASSWORD_LENGTH)
		preferences.edit()
			.putString(
				preferenceKey(receiverId),
				RaopCredentialCodec.encrypt(key(), receiverId, password)
			)
			.apply()
	}

	fun remove(receiverId: String) {
		preferences.edit { remove(preferenceKey(receiverId)) }
	}

	fun hasAny(): Boolean = preferences.all.isNotEmpty()

	fun clearAll() {
		preferences.edit { clear() }
	}

	private fun key(): SecretKey {
		val store = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
		(store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
		return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).run {
			init(
				KeyGenParameterSpec.Builder(
					KEY_ALIAS,
					KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
				)
					.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
					.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
					.setRandomizedEncryptionRequired(true)
					.build()
			)
			generateKey()
		}
	}

	private fun preferenceKey(receiverId: String): String = "raop_${
		MessageDigest.getInstance("SHA-256")
			.digest(receiverId.toByteArray(Charsets.UTF_8))
			.joinToString("") { "%02x".format(it.toInt() and 0xff) }
	}"

	private companion object {
		const val PREFERENCES = "raop_credentials"
		const val ANDROID_KEY_STORE = "AndroidKeyStore"
		const val KEY_ALIAS = "navic_raop_credentials_v1"
		const val MAX_PASSWORD_LENGTH = 1024
	}
}

internal object RaopCredentialCodec {
	private const val IV_LENGTH = 12
	private const val TAG_LENGTH_BITS = 128
	private const val MAX_ENCODED_LENGTH = 4096

	fun encrypt(key: SecretKey, receiverId: String, password: String): String {
		require(password.isNotEmpty() && password.length <= 1024)
		val cipher = Cipher.getInstance("AES/GCM/NoPadding")
		cipher.init(Cipher.ENCRYPT_MODE, key)
		cipher.updateAAD(receiverId.toByteArray(Charsets.UTF_8))
		val encrypted = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
		return Base64.getEncoder().encodeToString(cipher.iv + encrypted)
	}

	fun decrypt(key: SecretKey, receiverId: String, encrypted: String): String {
		require(encrypted.length <= MAX_ENCODED_LENGTH)
		val payload = Base64.getDecoder().decode(encrypted)
		require(payload.size > IV_LENGTH + TAG_LENGTH_BITS / 8)
		val cipher = Cipher.getInstance("AES/GCM/NoPadding")
		cipher.init(
			Cipher.DECRYPT_MODE,
			key,
			GCMParameterSpec(TAG_LENGTH_BITS, payload, 0, IV_LENGTH)
		)
		cipher.updateAAD(receiverId.toByteArray(Charsets.UTF_8))
		return cipher.doFinal(payload, IV_LENGTH, payload.size - IV_LENGTH).toString(Charsets.UTF_8)
	}
}
