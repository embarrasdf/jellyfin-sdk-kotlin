package org.jellyfin.sdk.api.ktor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

class FetchFailureTests : FunSpec({
	test("Reports a failed fetch as timeout") {
		val factory = KtorClientFactory()
		val api = factory.create(
			baseUrl = "http://127.0.0.1:1",
			accessToken = null,
			clientInfo = ClientInfo("client", "1"),
			deviceInfo = DeviceInfo("id", "device"),
			httpClientOptions = HttpClientOptions(),
			socketConnectionFactory = factory,
		)

		shouldThrow<TimeoutException> { api.request(HttpMethod.GET, "/test") }
	}
})
