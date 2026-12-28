package org.jellyfin.sdk.api.ktor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Completes the closing handshake started by a client.
 */
private open class ServerSocketListener : WebSocketListener() {
	override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
		webSocket.close(code, reason)
	}
}

/**
 * Verifies that the Ktor client behaves the same as the OkHttp client by running each test against both.
 */
class ClientParityTests : FunSpec({
	val factories = mapOf("OkHttp" to OkHttpFactory(), "Ktor" to KtorClientFactory())

	fun socketResponse(listener: WebSocketListener) = MockResponse.Builder().webSocketUpgrade(listener).build()

	suspend fun SocketConnection.connect(server: MockWebServer) = connect(
		url = server.url("/socket").toString(),
		clientName = "client",
		clientVersion = "1",
		deviceId = "id",
		deviceName = "device",
		accessToken = "token",
		languages = emptyList(),
	)

	factories.forEach { (name, factory) ->
		fun createApi(baseUrl: String) = (factory as ApiClientFactory).create(
			baseUrl = baseUrl,
			accessToken = "token",
			clientInfo = ClientInfo("client", "1"),
			deviceInfo = DeviceInfo("id", "device"),
			httpClientOptions = HttpClientOptions(),
			socketConnectionFactory = factory,
		)

		suspend fun withSocket(
			options: HttpClientOptions = HttpClientOptions(),
			body: suspend (MockWebServer, SocketConnection) -> Unit,
		) {
			val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
			val server = MockWebServer()
			server.start()
			try {
				withTimeout(20.seconds) {
					body(server, (factory as SocketConnectionFactory).create(options, scope))
				}
			} finally {
				scope.cancel()
				server.close()
			}
		}

		test("$name reports refused connections as timeout") {
			val port = ServerSocket(0).use { it.localPort }

			shouldThrow<TimeoutException> { createApi("http://127.0.0.1:$port").request(HttpMethod.GET, "/test") }
		}

		test("$name reports unknown hosts as timeout") {
			shouldThrow<TimeoutException> { createApi("http://jellyfin.invalid").request(HttpMethod.GET, "/test") }
		}

		test("$name reports untrusted certificates as insecure") {
			// Uses an address because localhost can also resolve to ::1, where the server doesn't listen
			val certificate = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
			val certificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()

			MockWebServer().use { server ->
				server.useHttps(certificates.sslSocketFactory())
				server.start(InetAddress.getByName("127.0.0.1"), 0)

				shouldThrow<SecureConnectionException> {
					createApi("https://127.0.0.1:${server.port}").request(HttpMethod.GET, "/test")
				}
			}
		}

		test("$name receives all socket messages in order") {
			withSocket { server, connection ->
				val expected = List(100) { "message $it" }
				server.enqueue(socketResponse(object : ServerSocketListener() {
					override fun onOpen(webSocket: WebSocket, response: Response) {
						expected.forEach(webSocket::send)
					}
				}))

				val received = async { connection.messages.take(expected.size).toList() }
				connection.connect(server) shouldBe true
				received.await() shouldContainExactly expected
				server.takeRequest().headers["Authorization"]?.contains("Token=\"token\"") shouldBe true
			}
		}

		test("$name sends socket messages and disconnects") {
			withSocket { server, connection ->
				server.enqueue(socketResponse(object : ServerSocketListener() {
					override fun onOpen(webSocket: WebSocket, response: Response) {
						webSocket.send("welcome")
					}

					override fun onMessage(webSocket: WebSocket, text: String) {
						webSocket.send("echo $text")
					}
				}))

				val received = async { connection.messages.take(2).toList() }
				connection.connect(server) shouldBe true
				connection.send("hello") shouldBe true
				received.await() shouldContainExactly listOf("welcome", "echo hello")

				connection.disconnect()
				connection.state.first { it is SocketApiState.Disconnected } shouldBe SocketApiState.Disconnected()
				connection.send("hello") shouldBe false
			}
		}

		test("$name keeps idle sockets connected") {
			val options = HttpClientOptions(requestTimeout = 500.milliseconds, socketTimeout = 500.milliseconds)
			withSocket(options) { server, connection ->
				server.enqueue(socketResponse(object : ServerSocketListener() {
					override fun onOpen(webSocket: WebSocket, response: Response) {
						webSocket.send("welcome")
					}
				}))

				connection.connect(server) shouldBe true
				delay(2.seconds)
				connection.state.value shouldBe SocketApiState.Connected
			}
		}

		test("$name reports an error when the socket is lost") {
			withSocket { server, connection ->
				server.enqueue(socketResponse(object : ServerSocketListener() {
					override fun onOpen(webSocket: WebSocket, response: Response) {
						webSocket.send("welcome")
					}

					override fun onMessage(webSocket: WebSocket, text: String) {
						webSocket.cancel()
					}
				}))

				connection.connect(server) shouldBe true
				connection.send("bye")
				val state = connection.state.first { it is SocketApiState.Disconnected }
				(state.shouldBeInstanceOf<SocketApiState.Disconnected>().error != null) shouldBe true
			}
		}

		test("$name fails to connect when the server rejects the socket") {
			withSocket { server, connection ->
				server.enqueue(MockResponse.Builder().code(403).build())

				connection.connect(server) shouldBe false
			}
		}
	}
})
