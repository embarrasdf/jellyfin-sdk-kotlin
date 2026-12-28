package org.jellyfin.sdk.api.client.util

internal fun String.encodeURLPart(): String = buildString {
	this@encodeURLPart.forEachCharacter { character ->
		val char = character.singleOrNull()
		when {
			char == null -> appendPercentEncoded(character)
			char.isUnreserved() -> append(char)
			char == ' ' -> append('+')
			else -> appendPercentEncoded(character)
		}
	}
}

internal fun Char.isUnreserved() =
	this in 'A'..'Z' ||
		this in 'a'..'z' ||
		this in '0'..'9' ||
		this in arrayOf('-', '_', '.', '~')

/**
 * Characters that must be percent-encoded inside an already percent-encoded URL path component.
 * Mirrors the set used by common HTTP URL implementations: everything outside is left as-is so
 * existing `%XX` escapes and path separators are preserved.
 */
private const val PATH_DELIMITERS_TO_ENCODE = " \"#<>?`{}|^\\"

/**
 * Percent-encode the characters that are not allowed in an (already-encoded) URL path, leaving
 * existing `%XX` escapes, path separators and other legal characters untouched.
 */
internal fun String.encodePathComponent(): String = buildString {
	this@encodePathComponent.forEachCharacter { character ->
		val char = character.singleOrNull()
		when {
			char == null -> appendPercentEncoded(character)
			char.code in 0x20..0x7E && char !in PATH_DELIMITERS_TO_ENCODE -> append(char)
			else -> appendPercentEncoded(character)
		}
	}
}

/**
 * Percent-encode a single query parameter key or value. Unreserved characters and the sub-delimiters
 * that are safe inside a query component are preserved; reserved characters that would change the
 * meaning of the query (space, `&`, `=`, `+`, `#`, `%`, …) and any non-ASCII bytes are encoded.
 */
internal fun String.encodeURLQueryComponent(): String = buildString {
	this@encodeURLQueryComponent.forEachCharacter { character ->
		val char = character.singleOrNull()
		when {
			char == null -> appendPercentEncoded(character)
			char.isUnreserved() -> append(char)
			char in QUERY_ALLOWED_DELIMITERS -> append(char)
			else -> appendPercentEncoded(character)
		}
	}
}

private val QUERY_ALLOWED_DELIMITERS = arrayOf('!', '$', '\'', '(', ')', '*', ',', ';', ':', '@', '/', '?')

/**
 * Invoke [action] for each character, keeping surrogate pairs (like emoji) together. Encoding the halves of a pair
 * separately would replace both with a question mark.
 */
private inline fun String.forEachCharacter(action: (character: String) -> Unit) {
	var index = 0
	while (index < length) {
		val isPair = this[index].isHighSurrogate() && getOrNull(index + 1)?.isLowSurrogate() == true
		val end = index + if (isPair) 2 else 1
		action(substring(index, end))
		index = end
	}
}

private fun StringBuilder.appendPercentEncoded(value: String) {
	value.encodeToByteArray().forEach { byte ->
		append("%", byte.toUByte().toString(16).uppercase().padStart(2, '0'))
	}
}

internal fun String.extractQuerystring(): Pair<String, String?> {
	val path = substringBefore('?')
	val querystring = if (path.length < length) substring(path.length + 1) else null

	return path to querystring
}
