package org.jellyfin.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CoroutineScope
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

internal object FakeClientFactory : ApiClientFactory, SocketConnectionFactory {
	override fun create(
		baseUrl: String?,
		accessToken: String?,
		clientInfo: ClientInfo,
		deviceInfo: DeviceInfo,
		httpClientOptions: HttpClientOptions,
		socketConnectionFactory: SocketConnectionFactory,
	): ApiClient = error("Not used")

	override fun create(clientOptions: HttpClientOptions, scope: CoroutineScope): SocketConnection = error("Not used")
}

class JellyfinOptionsTests : FunSpec({
	test("options can be created from common code on every platform") {
		val clientInfo = ClientInfo(name = "Test client", version = "1.0.0")
		val deviceInfo = DeviceInfo(id = "device-id", name = "Device")

		val jellyfin = createJellyfin {
			this.clientInfo = clientInfo
			this.deviceInfo = deviceInfo
			apiClientFactory = FakeClientFactory
			socketConnectionFactory = FakeClientFactory
		}

		jellyfin.clientInfo shouldBe clientInfo
		jellyfin.deviceInfo shouldBe deviceInfo
		jellyfin.options.apiClientFactory shouldBeSameInstanceAs FakeClientFactory
		jellyfin.options.socketConnectionFactory shouldBeSameInstanceAs FakeClientFactory
		jellyfin.options.minimumServerVersion shouldBe Jellyfin.minimumVersion
	}
})
