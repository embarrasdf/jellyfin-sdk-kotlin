package org.jellyfin.sdk.discovery

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.model.api.ServerDiscoveryInfo

private val logger = KotlinLogging.logger {}

/**
 * Used to discover Jellyfin servers in the local network.
 *
 * Local network discovery relies on UDP broadcasts, which are not available on this platform. The
 * [discover] function therefore always returns an empty flow.
 */
public actual class LocalServerDiscovery actual constructor(jellyfinOptions: JellyfinOptions) {
	public actual companion object {
		public actual val DISCOVERY_TIMEOUT: Int = 500 // ms
		public actual val DISCOVERY_MAX_SERVERS: Int = 15
	}

	public actual fun discover(
		timeout: Int,
		maxServers: Int,
	): Flow<ServerDiscoveryInfo> {
		logger.info { "Local server discovery is not supported on this platform" }
		return emptyFlow()
	}
}
