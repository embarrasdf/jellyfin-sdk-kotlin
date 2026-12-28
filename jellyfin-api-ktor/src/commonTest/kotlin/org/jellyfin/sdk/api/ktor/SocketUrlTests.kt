package org.jellyfin.sdk.api.ktor

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SocketUrlTests : FunSpec({
	fun createUrl(url: String, includeCredentials: Boolean = false) =
		createSocketUrl(url, "to ken", "device", includeCredentials).toString()

	test("Uses the WebSocket protocols") {
		createUrl("http://localhost/socket") shouldBe "ws://localhost/socket"
		createUrl("https://localhost/socket") shouldBe "wss://localhost/socket"
		createUrl("ws://localhost/socket") shouldBe "ws://localhost/socket"
		createUrl("wss://localhost/socket") shouldBe "wss://localhost/socket"
	}

	test("Keeps the port and path") {
		createUrl("http://localhost:8096/jellyfin/socket") shouldBe "ws://localhost:8096/jellyfin/socket"
		createUrl("https://localhost:8920/jellyfin/socket") shouldBe "wss://localhost:8920/jellyfin/socket"
	}

	test("Adds credentials to the query string when requested") {
		createUrl("https://localhost/socket", includeCredentials = true) shouldBe
			"wss://localhost/socket?ApiKey=to+ken&deviceId=device"
	}
})
