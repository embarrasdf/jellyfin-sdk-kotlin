package org.jellyfin.sdk.api.ktor

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlin.concurrent.Volatile
import kotlin.jvm.JvmOverloads
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/**
 * A multiplatform factory that creates Ktor-based [ApiClient] instances and WebSocket [SocketConnection]s.
 *
 * All [ApiClient]s and [SocketConnection]s created by one factory share the same Ktor [HttpClient] and therefore the
 * same engine and connection pool. Per-client state like the access token and [DeviceInfo] is kept in each
 * [KtorApiClient] and sent as headers with every request, so a single factory can serve any number of sessions.
 *
 * There are three ways to create a factory:
 *
 * - `KtorClientFactory()` or `KtorClientFactory { /* config */ }` uses the default engine for the current target (the
 *   engine dependency on the classpath: CIO on the JVM, OkHttp on Android, Darwin on Apple targets and the JS engine
 *   on web targets).
 * - `KtorClientFactory(engineFactory) { /* config */ }` (for example `KtorClientFactory(OkHttp)`) or
 *   `KtorClientFactory(engine)` uses an explicit engine.
 * - `KtorClientFactory(client)` uses a pre-built [HttpClient], for example one shared with the rest of an application
 *   or a client built on a `MockEngine` in tests.
 *
 * ## HttpClientOptions
 *
 * The timeouts from [HttpClientOptions] are applied per request using the [HttpTimeout] plugin, so different
 * [ApiClient]s can use different timeouts on the same [HttpClient]. Clients built by this factory always have the
 * plugin installed. When supplying your own [HttpClient], install [HttpTimeout] on it to have the timeouts applied;
 * without the plugin they are ignored.
 *
 * [HttpClientOptions.followRedirects] is a property of a Ktor [HttpClient], not of a request. Clients built by this
 * factory honor it (the factory keeps at most two clients, one that follows redirects and one that does not, sharing
 * a single engine). A supplied [HttpClient] is used as-is, so its own `followRedirects` setting applies and the option
 * is ignored.
 *
 * WebSocket connections need the [WebSockets] plugin. Clients built by this factory always have it installed. When
 * supplying your own [HttpClient], install [WebSockets] on it to use [ApiClient.webSocket].
 *
 * ## Ownership
 *
 * Clients built by the factory are owned by the factory and closed with [close]. A supplied [HttpClient] or
 * [HttpClientEngine] is owned by the caller: the factory never closes it, and the caller must keep it open for as long
 * as any [ApiClient] created by the factory is in use. [KtorApiClient] and [KtorSocketConnection] never close the
 * [HttpClient] they use, so there is nothing to close per [ApiClient].
 */
public class KtorClientFactory private constructor(
	private val sharedClient: HttpClient?,
	private val clientBuilder: ((HttpClientConfig<*>.() -> Unit) -> HttpClient)?,
) : ApiClientFactory, SocketConnectionFactory, AutoCloseable {
	/**
	 * Create a factory that builds its [HttpClient] with the default engine for the current target.
	 *
	 * The [configure] block is applied to the [HttpClient] after the defaults from this factory, and can be used to
	 * install additional plugins or change the defaults. It can not select an engine: use the `KtorClientFactory`
	 * function accepting an [HttpClientEngineFactory], or the constructor accepting an [HttpClientEngine] instead.
	 */
	@JvmOverloads
	public constructor(
		configure: HttpClientConfig<*>.() -> Unit = {},
	) : this(
		sharedClient = null,
		clientBuilder = { defaults ->
			HttpClient {
				defaults()
				configure()
			}
		},
	)

	/**
	 * Create a factory that builds its [HttpClient] on top of the given [engine]. The engine is owned by the caller and
	 * is not closed by [close].
	 *
	 * The [configure] block is applied to the [HttpClient] after the defaults from this factory.
	 */
	@JvmOverloads
	public constructor(
		engine: HttpClientEngine,
		configure: HttpClientConfig<*>.() -> Unit = {},
	) : this(
		sharedClient = null,
		clientBuilder = { defaults ->
			HttpClient(engine) {
				defaults()
				configure()
			}
		},
	)

	/**
	 * Create a factory that uses the given [client] for all requests and WebSocket connections. The client is owned by
	 * the caller and is not closed by [close].
	 *
	 * See the class documentation for how [HttpClientOptions] apply to a supplied client. In short: install the
	 * [HttpTimeout] plugin to honor timeouts and the [WebSockets] plugin to use WebSockets.
	 */
	public constructor(
		client: HttpClient,
	) : this(
		sharedClient = client,
		clientBuilder = null,
	)

	internal companion object {
		internal fun <T : HttpClientEngineConfig> fromEngineFactory(
			engineFactory: HttpClientEngineFactory<T>,
			configure: HttpClientConfig<T>.() -> Unit,
		) = KtorClientFactory(
			sharedClient = null,
			clientBuilder = { defaults ->
				HttpClient(engineFactory) {
					defaults()
					configure()
				}
			},
		)
	}

	@Volatile
	private var closed = false

	// The factory owned client, following redirects
	private val ownedClient = lazy {
		requireNotNull(clientBuilder).invoke { applyDefaults(HttpClientOptions(followRedirects = true)) }
	}

	// A copy of the owned client that does not follow redirects. It shares the engine (and connection pool) of the
	// owned client.
	private val ownedNonRedirectingClient = lazy {
		ownedClient.value.config { followRedirects = false }
	}

	/**
	 * Get the [HttpClient] used for the given [httpClientOptions]. This is the supplied client when the factory was
	 * created with one, or a client owned by this factory otherwise.
	 *
	 * Throws an [IllegalStateException] when the factory is closed.
	 */
	public fun getClient(httpClientOptions: HttpClientOptions): HttpClient {
		if (sharedClient != null) return sharedClient

		check(!closed) { "The KtorClientFactory is closed" }
		return if (httpClientOptions.followRedirects) ownedClient.value else ownedNonRedirectingClient.value
	}

	override fun create(
		baseUrl: String?,
		accessToken: String?,
		clientInfo: ClientInfo,
		deviceInfo: DeviceInfo,
		httpClientOptions: HttpClientOptions,
		socketConnectionFactory: SocketConnectionFactory,
	): ApiClient = KtorApiClient(
		client = getClient(httpClientOptions),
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
		client = getClient(clientOptions),
		scope = scope,
	)

	/**
	 * Create a new, standalone [HttpClient] with the [HttpClientOptions] applied to it. The returned client is not
	 * shared with or managed by this factory: the caller owns it and must close it.
	 *
	 * This is not supported for a factory created with a pre-built [HttpClient] and throws an
	 * [IllegalStateException] in that case.
	 */
	public fun createClient(httpClientOptions: HttpClientOptions): HttpClient {
		val builder = checkNotNull(clientBuilder) {
			"createClient() is not supported when the KtorClientFactory uses a supplied HttpClient"
		}
		return builder { applyDefaults(httpClientOptions) }
	}

	/**
	 * Close the [HttpClient]s owned by this factory. A supplied [HttpClient] or [HttpClientEngine] is not closed.
	 * [ApiClient]s created by this factory can not be used after closing it.
	 */
	override fun close() {
		closed = true
		if (ownedNonRedirectingClient.isInitialized()) ownedNonRedirectingClient.value.close()
		if (ownedClient.isInitialized()) ownedClient.value.close()
	}
}

/**
 * Create a [KtorClientFactory] that builds its [HttpClient] with the given [engineFactory], for example `OkHttp`,
 * `CIO`, `Darwin` or `Js`. The factory owns the client and its engine, and closes them in [KtorClientFactory.close].
 *
 * The [configure] block is applied to the [HttpClient] after the defaults from the factory, and can be used to
 * configure the engine with `engine { }`.
 */
@JvmOverloads
public fun <T : HttpClientEngineConfig> KtorClientFactory(
	engineFactory: HttpClientEngineFactory<T>,
	configure: HttpClientConfig<T>.() -> Unit = {},
): KtorClientFactory = KtorClientFactory.fromEngineFactory(engineFactory, configure)

private fun HttpClientConfig<*>.applyDefaults(httpClientOptions: HttpClientOptions) {
	expectSuccess = false
	followRedirects = httpClientOptions.followRedirects

	install(HttpTimeout) {
		connectTimeoutMillis = httpClientOptions.connectTimeout.inWholeMilliseconds
		requestTimeoutMillis = httpClientOptions.requestTimeout.inWholeMilliseconds
		socketTimeoutMillis = httpClientOptions.socketTimeout.inWholeMilliseconds
	}

	install(WebSockets)
}
