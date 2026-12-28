package org.jellyfin.sdk.api.ktor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.supervisorScope
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

class KtorApiClientTests : FunSpec({
	fun createApi(engine: MockEngine) = KtorApiClient(
		client = HttpClient(engine),
		initialBaseUrl = "http://localhost",
		initialAccessToken = "token",
		initialClientInfo = ClientInfo("client", "1"),
		initialDeviceInfo = DeviceInfo("id", "device"),
		httpClientOptions = HttpClientOptions(),
		socketConnectionFactory = SocketConnectionFactory { _, _ -> error("Not used") },
	)

	test("Returns the response") {
		val api = createApi(MockEngine { respond("content") })

		api.request(HttpMethod.GET, "/test").body.decodeToString() shouldBe "content"
	}

	test("Reports unexpected status codes") {
		val api = createApi(MockEngine { respondError(HttpStatusCode.Unauthorized) })

		shouldThrow<InvalidStatusException> { api.request(HttpMethod.GET, "/test") }.status shouldBe 401
	}

	test("Reports unknown failures") {
		val api = createApi(MockEngine { error("Unexpected") })

		shouldThrow<ApiClientException> { api.request(HttpMethod.GET, "/test") }
	}

	test("Does not wrap cancellation") {
		val requestStarted = CompletableDeferred<Unit>()
		val failure = CompletableDeferred<Throwable>()
		val api = createApi(
			MockEngine {
				requestStarted.complete(Unit)
				awaitCancellation()
			}
		)

		supervisorScope {
			val request = async {
				try {
					api.request(HttpMethod.GET, "/test")
				} catch (err: Throwable) {
					failure.complete(err)
					throw err
				}
			}
			requestStarted.await()
			request.cancel()
			(failure.await() is CancellationException) shouldBe true
		}
	}
})
