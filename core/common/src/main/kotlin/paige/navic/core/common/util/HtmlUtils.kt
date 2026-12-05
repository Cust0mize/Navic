/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.common.util

object HtmlUtils {
	private val HTML_TAG_REGEX = Regex("<[^>]*>")

	fun unescapeHtml(html: String): String {
		return html
			.replace("&amp;", "&")
			.replace("&quot;", "\"")
			.replace("&#39;", "'")
			.replace("&apos;", "'")
			.replace("&#039;", "'")
			.replace("&lt;", "<")
			.replace("&gt;", ">")
			.replace("&nbsp;", " ")
			.trim()
	}

	fun stripHtml(html: String): String {
		return unescapeHtml(html.replace(HTML_TAG_REGEX, ""))
	}

	fun cleanBiographyHtml(html: String): String {
		val plainText = stripHtml(html)
		val disclaimerIndex = plainText.indexOf("User-contributed text is available under", ignoreCase = true)
		return if (disclaimerIndex > 0) {
			plainText.substring(0, disclaimerIndex).trim()
		} else {
			plainText
		}
	}

	fun extractMetaContent(html: String, propertyOrName: String): String? {
		val pattern1 = Regex("""<meta\s+(?:property|name)=["']$propertyOrName["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
		val pattern2 = Regex("""<meta\s+content=["']([^"']+)["']\s+(?:property|name)=["']$propertyOrName["']""", RegexOption.IGNORE_CASE)
		val match = pattern1.find(html)?.groupValues?.get(1)
			?: pattern2.find(html)?.groupValues?.get(1)
		return match?.let { unescapeHtml(it) }
	}

	fun extractOpenGraphImage(html: String): String? {
		return extractMetaContent(html, "og:image")
	}
}
