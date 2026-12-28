package org.jellyfin.sdk

import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.ServerVersion

public expect class JellyfinOptions {
	public val clientInfo: ClientInfo?
	public val deviceInfo: DeviceInfo?
	public val apiClientFactory: ApiClientFactory
	public val socketConnectionFactory: SocketConnectionFactory
	public val minimumServerVersion: ServerVersion

	/**
	 * Builder for [JellyfinOptions]. Platforms may add additional properties, like the Android context.
	 */
	@Suppress("EmptyDefaultConstructor")
	public class Builder() {
		public var clientInfo: ClientInfo?
		public var deviceInfo: DeviceInfo?
		public var apiClientFactory: ApiClientFactory?
		public var socketConnectionFactory: SocketConnectionFactory?
		public var minimumServerVersion: ServerVersion

		public fun build(): JellyfinOptions
	}

	public companion object
}

public inline fun createJellyfinOptions(
	init: JellyfinOptions.Builder.() -> Unit,
): JellyfinOptions = JellyfinOptions.Builder().apply(init).build()
