package org.jellyfin.sdk.api.ktor

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/**
 * A multiplatform factory that creates Ktor-based [ApiClient] instances and WebSocket
 * [SocketConnection]s. The engine is resolved from the Ktor engine present on the classpath for the
 * current target (CIO on JVM, Darwin on Apple targets and the JS engine on web targets).
 *
 * The optional [configure] block can be used to customize the underlying Ktor [HttpClient], for
 * example to install additional plugins or use a specific engine.
 */
public class KtorClientFactory(
	private val configure: HttpClientConfig<*>.() -> Unit = {},
) : ApiClientFactory, SocketConnectionFactory {
	override fun create(
		baseUrl: String?,
		accessToken: String?,
		clientInfo: ClientInfo,
		deviceInfo: DeviceInfo,
		httpClientOptions: HttpClientOptions,
		socketConnectionFactory: SocketConnectionFactory,
	): ApiClient = KtorApiClient(
		client = createClient(httpClientOptions),
		initialBaseUrl = baseUrl,
		initialAccessToken = accessToken,
		initialClientInfo = clientInfo,
		initialDeviceInfo = deviceInfo,
		httpClientOptions = httpClientOptions,
		socketConnectionFactory = socketConnectionFactory,
	)

	override fun create(
		clientOptions: HttpClientOptions,
		scope: CoroutineScope,
	): SocketConnection = KtorSocketConnection(
		client = createClient(clientOptions),
		scope = scope,
	)

	/**
	 * Create a new [HttpClient] instance with the [HttpClientOptions] applied to it.
	 */
	public fun createClient(httpClientOptions: HttpClientOptions): HttpClient = HttpClient {
		expectSuccess = false
		followRedirects = httpClientOptions.followRedirects

		install(HttpTimeout) {
			connectTimeoutMillis = httpClientOptions.connectTimeout.inWholeMilliseconds
			requestTimeoutMillis = httpClientOptions.requestTimeout.inWholeMilliseconds
			socketTimeoutMillis = httpClientOptions.socketTimeout.inWholeMilliseconds
		}

		install(WebSockets)

		configure()
	}
}
