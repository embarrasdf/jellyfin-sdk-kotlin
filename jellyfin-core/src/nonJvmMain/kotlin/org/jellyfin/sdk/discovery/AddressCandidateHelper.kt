package org.jellyfin.sdk.discovery

import io.github.oshai.kotlinlogging.KotlinLogging

private val logger = KotlinLogging.logger {}

/**
 * Parses the given [input] and allows to fix common mistakes.
 *
 * This is a pure-Kotlin implementation used on targets without an okhttp based URL parser. It covers
 * the common cases (host, optional scheme and port, IPv4 and bracketed IPv6 hosts) but does not
 * normalize hosts the way the JVM implementation does.
 */
public actual class AddressCandidateHelper actual constructor(
	private val input: String,
) {
	public actual companion object {
		/**
		 * Default HTTP port for Jellyfin
		 */
		public actual val JF_HTTP_PORT: Int = 8096

		/**
		 * Default HTTPS port for Jellyfin
		 */
		public actual val JF_HTTPS_PORT: Int = 8920

		private const val PROTOCOL_HTTP: String = "http://"
		private const val PROTOCOL_HTTPS: String = "https://"

		private const val DEFAULT_HTTP_PORT: Int = 80
		private const val DEFAULT_HTTPS_PORT: Int = 443
	}

	private data class Candidate(val secure: Boolean, val host: String, val port: Int?) {
		val scheme: String get() = if (secure) "https" else "http"
		val effectivePort: Int get() = port ?: if (secure) DEFAULT_HTTPS_PORT else DEFAULT_HTTP_PORT

		fun toUrlString(): String = buildString {
			append(scheme)
			append("://")
			append(host)
			if (port != null) {
				append(':')
				append(port)
			}
		}
	}

	private val candidates = mutableSetOf<Candidate>()

	init {
		@Suppress("TooGenericExceptionCaught")
		try {
			logger.debug { "Input is $input" }

			if (input.isNotBlank()) {
				val withScheme = when {
					input.startsWith(PROTOCOL_HTTP, ignoreCase = true) ||
						input.startsWith(PROTOCOL_HTTPS, ignoreCase = true) -> input

					else -> PROTOCOL_HTTP + input
				}
				parse(withScheme)?.let { candidates.add(it) }
			}
		} catch (error: Exception) {
			logger.error(error) { "Input $input could not be parsed" }
		}
	}

	private fun parse(url: String): Candidate? {
		val secure = url.startsWith(PROTOCOL_HTTPS, ignoreCase = true)
		val authority = url.substringAfter("://").substringBefore('/')
		if (authority.isBlank()) return null

		val host: String
		val port: Int?
		if (authority.startsWith('[')) {
			// Bracketed IPv6 host
			val closingBracket = authority.indexOf(']')
			if (closingBracket < 0) return null
			host = authority.substring(0, closingBracket + 1)
			val remainder = authority.substring(closingBracket + 1)
			port = when {
				remainder.isEmpty() -> null
				remainder.startsWith(':') -> remainder.drop(1).toIntOrNull() ?: return null
				else -> return null
			}
		} else {
			val separator = authority.lastIndexOf(':')
			if (separator >= 0) {
				host = authority.substring(0, separator)
				port = authority.substring(separator + 1).toIntOrNull() ?: return null
			} else {
				host = authority
				port = null
			}
		}

		if (host.isBlank()) return null
		return Candidate(secure, host, port)
	}

	public actual fun addProtocolCandidates() {
		logger.debug { "Adding protocol candidates" }

		candidates
			.filterNot { it.secure }
			.forEach { candidate ->
				val securePort = if (candidate.port == DEFAULT_HTTP_PORT) DEFAULT_HTTPS_PORT else candidate.port
				candidates.add(candidate.copy(secure = true, port = securePort))
			}
	}

	public actual fun addPortCandidates() {
		logger.debug { "Adding port candidates" }

		candidates
			.filter { it.port == null }
			.forEach { candidate ->
				candidates.add(candidate.copy(port = JF_HTTP_PORT))
				if (candidate.secure) candidates.add(candidate.copy(port = JF_HTTPS_PORT))
			}
	}

	public actual fun addCommonCandidates() {
		logger.debug { "Adding common candidates" }

		addProtocolCandidates()
		addPortCandidates()
	}

	@Suppress("MagicNumber")
	private fun Candidate.score(): Int {
		var score = 0

		score += if (secure) 5 else -5

		when (effectivePort) {
			JF_HTTP_PORT -> score += 2
			JF_HTTPS_PORT -> score -= 1
		}

		if (secure && effectivePort == DEFAULT_HTTPS_PORT) score += 3
		if (!secure && effectivePort == DEFAULT_HTTP_PORT) score += 3

		return score
	}

	public actual fun getCandidates(): Collection<String> = candidates
		.sortedByDescending { it.score() }
		.map { it.toUrlString() }
}
