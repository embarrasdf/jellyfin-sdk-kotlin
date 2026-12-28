package org.jellyfin.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

class JellyfinTests : FunSpec({
	test("Creates an api with the default client") {
		val jellyfin = createJellyfin {
			clientInfo = ClientInfo("client", "1")
			deviceInfo = DeviceInfo("id", "device")
		}

		jellyfin.createApi(baseUrl = "http://localhost").baseUrl shouldBe "http://localhost"
	}
})
