package org.jellyfin.sdk.discovery

import io.github.oshai.kotlinlogging.KotlinLogging

private val logger = KotlinLogging.logger {}

/**
 * Parses the given [input] and allows to fix common mistakes.
 *
 * This is a pure-Kotlin implementation used on targets without an okhttp based URL parser.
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
	}

	private val candidates = mutableSetOf<ServerAddress>()

	init {
		logger.debug { "Input is $input" }

		if (input.isNotBlank()) {
			val address = ServerAddress.parse(input)
			if (address != null) candidates.add(address)
			else logger.error { "Input $input could not be parsed" }
		}
	}

	/**
	 * Add an HTTPS candidate for each HTTP candidate
	 */
	public actual fun addProtocolCandidates() {
		logger.debug { "Adding protocol candidates" }

		candidates
			.filterNot { it.secure }
			.forEach {
				val port = if (it.hasDefaultPort) ServerAddress.defaultPort(secure = true) else it.port
				candidates.add(it.copy(secure = true, port = port))
			}
	}

	/**
	 * Add a candidate using Jellyfin ports for each candidate without a specified port or
	 * protocol-default port.
	 */
	public actual fun addPortCandidates() {
		logger.debug { "Adding port candidates" }

		candidates
			.filter { it.hasDefaultPort }
			.forEach {
				candidates.add(it.copy(port = JF_HTTP_PORT))
				if (it.secure) candidates.add(it.copy(port = JF_HTTPS_PORT))
			}
	}

	/**
	 * Applies all fixes to the [input].
	 */
	public actual fun addCommonCandidates() {
		logger.debug { "Adding common candidates" }

		addProtocolCandidates()
		addPortCandidates()
	}

	@Suppress("MagicNumber")
	private fun ServerAddress.score(): Int {
		var score = 0

		// HTTP is less secure, try a secure option first
		score += if (secure) 5 else -5

		when (port) {
			JF_HTTP_PORT -> score += 2
			JF_HTTPS_PORT -> score -= 1 // Using the Jellyfin HTTPS port is not common
		}

		// Prefer default port for used protocol
		if (hasDefaultPort) score += 3

		return score
	}

	/**
	 * Returns all unique candidates sorted by priority.
	 *
	 * The priority is based on a few rules:
	 * - HTTPS before HTTP
	 * - Jellyfin ports before protocol default ports
	 */
	public actual fun getCandidates(): Collection<String> = candidates
		.sortedByDescending { it.score() }
		.map { it.toUrlString() }
}
