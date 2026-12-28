package org.jellyfin.sdk

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.jellyfin.sdk.model.DeviceInfo

class AndroidJellyfinOptionsTests : FunSpec({
	test("context is optional when deviceInfo is set") {
		val deviceInfo = DeviceInfo(id = "device-id", name = "Device")

		val options = createJellyfinOptions {
			this.deviceInfo = deviceInfo
			apiClientFactory = FakeClientFactory
			socketConnectionFactory = FakeClientFactory
		}

		options.context shouldBe null
		options.deviceInfo shouldBe deviceInfo
	}

	test("either context or deviceInfo is required") {
		val exception = shouldThrow<IllegalArgumentException> {
			createJellyfinOptions {
				apiClientFactory = FakeClientFactory
				socketConnectionFactory = FakeClientFactory
			}
		}

		exception.message shouldContain "deviceInfo"
	}
})
