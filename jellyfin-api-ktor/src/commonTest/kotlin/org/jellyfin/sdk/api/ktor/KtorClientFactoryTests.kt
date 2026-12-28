package org.jellyfin.sdk.api.ktor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.isActive
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticationApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import kotlin.time.Duration.Companion.seconds

private val clientInfo = ClientInfo(name = "TestClient", version = "1.0.0")

private fun MockRequestHandleScope.respondJson(json: String = "{}"): HttpResponseData = respond(
	content = json,
	status = HttpStatusCode.OK,
	headers = headersOf(HttpHeaders.ContentType, "application/json"),
)

private fun KtorClientFactory.createApi(
	deviceId: String,
	accessToken: String? = null,
	httpClientOptions: HttpClientOptions = HttpClientOptions(),
): ApiClient = create(
	baseUrl = "https://jellyfin.example",
	accessToken = accessToken,
	clientInfo = clientInfo,
	deviceInfo = DeviceInfo(id = deviceId, name = "Device-$deviceId"),
	httpClientOptions = httpClientOptions,
	socketConnectionFactory = this,
)

class KtorClientFactoryTests : FunSpec({
	test("supplied HttpClient is shared by all ApiClients") {
		val requests = mutableListOf<HttpRequestData>()
		val client = HttpClient(MockEngine { request ->
			requests += request
			respondJson()
		})
		val factory = KtorClientFactory(client)

		factory.getClient(HttpClientOptions()) shouldBeSameInstanceAs client
		factory.getClient(HttpClientOptions(followRedirects = false)) shouldBeSameInstanceAs client

		factory.createApi(deviceId = "device-1", accessToken = "token-1").request(pathTemplate = "/System/Info")
		factory.createApi(deviceId = "device-2", accessToken = "token-2").request(pathTemplate = "/System/Info")

		requests shouldHaveSize 2
		requests[0].url.toString() shouldBe "https://jellyfin.example/System/Info"
		requests[0].headers[HttpHeaders.Authorization] shouldBe "MediaBrowser " +
			"""Client="TestClient", Version="1.0.0", DeviceId="device-1", Device="Device-device-1", Token="token-1""""
		requests[1].headers[HttpHeaders.Authorization] shouldBe "MediaBrowser " +
			"""Client="TestClient", Version="1.0.0", DeviceId="device-2", Device="Device-device-2", Token="token-2""""
	}

	test("Authorization header follows updates to the ApiClient") {
		val requests = mutableListOf<HttpRequestData>()
		val factory = KtorClientFactory(HttpClient(MockEngine { request ->
			requests += request
			respondJson("""{"AccessToken":"new-token"}""")
		}))
		val api = factory.createApi(deviceId = "device-1")

		val result by api.authenticationApi.authenticateUserByName(username = "demo", password = "")
		api.update(accessToken = result.accessToken)
		api.request(pathTemplate = "/Users/Me")

		requests shouldHaveSize 2
		requests[0].url.encodedPath shouldBe "/Users/AuthenticateByName"
		requests[0].headers[HttpHeaders.Authorization]!! shouldContain """DeviceId="device-1""""
		requests[0].headers[HttpHeaders.Authorization]!! shouldNotContain "Token="
		requests[1].headers[HttpHeaders.Authorization]!! shouldContain """DeviceId="device-1""""
		requests[1].headers[HttpHeaders.Authorization]!! shouldContain """Token="new-token""""
	}

	test("supplied engine is used and not closed by the factory") {
		val requests = mutableListOf<HttpRequestData>()
		val engine = MockEngine { request ->
			requests += request
			respondJson()
		}
		val factory = KtorClientFactory(engine)

		factory.createApi(deviceId = "device-1", accessToken = "token").request(pathTemplate = "/System/Info")
		requests shouldHaveSize 1

		factory.close()
		engine.isActive shouldBe true
		shouldThrow<IllegalStateException> { factory.getClient(HttpClientOptions()) }
		engine.close()
	}

	test("engine factory is used and engine can be configured") {
		val requests = mutableListOf<HttpRequestData>()
		val factory = KtorClientFactory(MockEngine) {
			engine {
				addHandler { request ->
					requests += request
					respondJson()
				}
			}
		}

		factory.createApi(deviceId = "device-1").request(pathTemplate = "/System/Info")
		requests shouldHaveSize 1
		factory.close()
	}

	test("factory owned clients are reused and honor followRedirects") {
		val factory = KtorClientFactory(MockEngine { respondJson() })

		val redirecting = factory.getClient(HttpClientOptions(followRedirects = true))
		val nonRedirecting = factory.getClient(HttpClientOptions(followRedirects = false))

		factory.getClient(HttpClientOptions(followRedirects = true, requestTimeout = 1.seconds)) shouldBeSameInstanceAs
			redirecting
		redirecting shouldNotBeSameInstanceAs nonRedirecting

		factory.close()
		redirecting.isActive shouldBe false
		nonRedirecting.isActive shouldBe false
	}

	test("timeouts from HttpClientOptions are applied per request") {
		val requests = mutableListOf<HttpRequestData>()
		val factory = KtorClientFactory(MockEngine { request ->
			requests += request
			respondJson()
		})

		factory.createApi(
			deviceId = "device-1",
			httpClientOptions = HttpClientOptions(requestTimeout = 5.seconds, connectTimeout = 2.seconds),
		).request(pathTemplate = "/System/Info")
		factory.createApi(
			deviceId = "device-2",
			httpClientOptions = HttpClientOptions(requestTimeout = 10.seconds, connectTimeout = 3.seconds),
		).request(pathTemplate = "/System/Info")

		val timeouts = requests.map { it.getCapabilityOrNull(HttpTimeoutCapability) }
		timeouts[0] shouldNotBe null
		timeouts[0]?.requestTimeoutMillis shouldBe 5_000
		timeouts[0]?.connectTimeoutMillis shouldBe 2_000
		timeouts[1]?.requestTimeoutMillis shouldBe 10_000
		timeouts[1]?.connectTimeoutMillis shouldBe 3_000

		factory.close()
	}

	test("supplied client without HttpTimeout does not get timeouts") {
		val requests = mutableListOf<HttpRequestData>()
		val factory = KtorClientFactory(HttpClient(MockEngine { request ->
			requests += request
			respondJson()
		}))

		factory.createApi(deviceId = "device-1").request(pathTemplate = "/System/Info")
		requests.single().getCapabilityOrNull(HttpTimeoutCapability) shouldBe null
	}

	test("supplied client is not closed by the factory") {
		val client = HttpClient(MockEngine { respondJson() })
		val factory = KtorClientFactory(client)

		shouldThrow<IllegalStateException> { factory.createClient(HttpClientOptions()) }
		factory.close()
		client.isActive shouldBe true
		factory.getClient(HttpClientOptions()) shouldBeSameInstanceAs client
		client.close()
	}
})
