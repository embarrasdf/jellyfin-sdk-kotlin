package org.jellyfin.sdk

import android.content.Context
import org.jellyfin.sdk.android.androidDevice
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.ServerVersion

/**
 * Options for the [Jellyfin] instance on Android.
 *
 * An Android [Context] is only needed to derive a default [DeviceInfo] with [androidDevice]. When [deviceInfo] is
 * supplied the [context] may be omitted, which allows constructing the [Jellyfin] instance from shared
 * (multiplatform) code. The SDK does not use the [context] for anything else.
 */
public actual data class JellyfinOptions(
	/**
	 * The Android context used to derive the default [deviceInfo], or null when [deviceInfo] was supplied without a
	 * context.
	 */
	public val context: Context?,
	public actual val clientInfo: ClientInfo?,
	public actual val deviceInfo: DeviceInfo?,
	public actual val apiClientFactory: ApiClientFactory,
	public actual val socketConnectionFactory: SocketConnectionFactory,
	public actual val minimumServerVersion: ServerVersion,
) {
	public actual class Builder {
		/**
		 * The Android context. Required when [deviceInfo] is not set, in which case it is used to create the device
		 * information with [androidDevice]. Optional otherwise.
		 */
		public var context: Context? = null
		public actual var clientInfo: ClientInfo? = null

		/**
		 * The device information. When not set, it is derived from [context] using [androidDevice].
		 */
		public actual var deviceInfo: DeviceInfo? = null
		public actual var apiClientFactory: ApiClientFactory? = null
		public actual var socketConnectionFactory: SocketConnectionFactory? = null
		public actual var minimumServerVersion: ServerVersion = Jellyfin.minimumVersion

		private val defaultClientFactory by lazy { OkHttpFactory() }

		/**
		 * Build the options.
		 *
		 * Throws an [IllegalArgumentException] when neither [deviceInfo] nor [context] is set.
		 */
		public actual fun build(): JellyfinOptions {
			val context = context
			val deviceInfo = deviceInfo ?: requireNotNull(context) {
				"Either deviceInfo or an Android context is required when using the jellyfin-android platform. " +
					"Set deviceInfo, or set context to derive the device information from the Android device."
			}.let(::androidDevice)

			return JellyfinOptions(
				context = context,
				clientInfo = clientInfo,
				deviceInfo = deviceInfo,
				apiClientFactory = apiClientFactory ?: defaultClientFactory,
				socketConnectionFactory = socketConnectionFactory ?: defaultClientFactory,
				minimumServerVersion = minimumServerVersion,
			)
		}
	}

	public actual companion object
}
