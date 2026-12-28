package org.jellyfin.sdk.discovery

private const val PROTOCOL_HTTP: String = "http://"
private const val PROTOCOL_HTTPS: String = "https://"
private const val DEFAULT_HTTP_PORT: Int = 80
private const val DEFAULT_HTTPS_PORT: Int = 443
private const val MAX_PORT: Int = 65535

private const val HEX_RADIX = 16
private const val IPV6_GROUPS = 8
private const val IPV6_GROUP_LENGTH = 4

private val INVALID_HOST_CHARACTERS = Regex("[\\s\\u0000-\\u001F\\u007F\"#%/:<>?@\\[\\\\\\]^`{|}]")

/**
 * The parts of a server URL used by [AddressCandidateHelper]. Pure Kotlin counterpart of the okhttp HttpUrl used on the
 * JVM. The [path] is empty or starts with a slash and never ends with one.
 */
internal data class ServerAddress(
	val secure: Boolean,
	val host: String,
	val port: Int,
	val path: String,
) {
	val hasDefaultPort: Boolean get() = port == defaultPort(secure)

	fun toUrlString(): String = buildString {
		append(if (secure) PROTOCOL_HTTPS else PROTOCOL_HTTP)
		append(host)
		if (!hasDefaultPort) append(':').append(port)
		if (path.isNotEmpty()) append(path).append('/')
	}

	companion object {
		fun defaultPort(secure: Boolean): Int = if (secure) DEFAULT_HTTPS_PORT else DEFAULT_HTTP_PORT

		/**
		 * Parse the [input], using http when it does not contain a protocol. The query string and fragment are ignored.
		 * Returns null when the input is invalid.
		 */
		fun parse(input: String): ServerAddress? {
			val trimmed = input.trim()
			val secure = trimmed.startsWith(PROTOCOL_HTTPS, ignoreCase = true)
			val address = when {
				secure -> trimmed.drop(PROTOCOL_HTTPS.length)
				trimmed.startsWith(PROTOCOL_HTTP, ignoreCase = true) -> trimmed.drop(PROTOCOL_HTTP.length)
				else -> trimmed
			}.substringBefore('#').substringBefore('?')

			val authority = address.substringBefore('/')
			val path = address.drop(authority.length).trimEnd('/')

			// The port separator is the first colon after the host, which contains colons itself for IPv6 addresses
			val hostEnd = authority.indexOf(':', startIndex = authority.indexOf(']') + 1).takeIf { it >= 0 } ?: authority.length
			val host = parseHost(authority.take(hostEnd))
			val port = when (hostEnd) {
				authority.length -> defaultPort(secure)
				else -> authority.drop(hostEnd + 1).takeIf { it.all(Char::isAsciiDigit) }?.toIntOrNull()
			}

			return if (host == null || port !in 1..MAX_PORT) null
			else ServerAddress(secure, host, requireNotNull(port), path)
		}
	}
}

private fun Char.isAsciiDigit() = this in '0'..'9'

private fun parseHost(host: String): String? = when {
	host.startsWith('[') && host.endsWith(']') -> normalizeIpv6(host.substring(1, host.length - 1))?.let { "[$it]" }
	host.isEmpty() || INVALID_HOST_CHARACTERS.containsMatchIn(host) -> null
	else -> host.lowercase()
}

/**
 * Convert an IPv6 address to its canonical notation. Returns null when the address is invalid.
 */
private fun normalizeIpv6(address: String): String? {
	val halves = address.split("::")
	val groups = halves.map { half -> if (half.isEmpty()) emptyList() else half.split(':').map(::parseIpv6Group) }
	val count = groups.sumOf { it.size }

	val expanded = when (halves.size) {
		1 -> groups.single()
		2 -> groups.first() + List((IPV6_GROUPS - count).coerceAtLeast(0)) { 0 } + groups.last()
		else -> emptyList()
	}.filterNotNull()

	// The double colon replaces at least one group
	val isValid = expanded.size == IPV6_GROUPS && (halves.size == 1 || count < IPV6_GROUPS)
	return if (isValid) formatIpv6(expanded) else null
}

private fun parseIpv6Group(group: String): Int? = group
	.takeIf { it.length in 1..IPV6_GROUP_LENGTH && it.first().isLetterOrDigit() }
	?.toIntOrNull(HEX_RADIX)

private fun formatIpv6(groups: List<Int>): String {
	// Find the first longest sequence of at least two zeros, this is written as a double colon
	val zeros = groups.indices
		.map { start -> start until start + groups.drop(start).takeWhile { it == 0 }.size }
		.maxBy { it.count() }
		.takeIf { it.count() > 1 }

	fun List<Int>.format() = joinToString(":") { it.toString(HEX_RADIX) }

	return if (zeros == null) groups.format()
	else groups.take(zeros.first).format() + "::" + groups.drop(zeros.last + 1).format()
}
