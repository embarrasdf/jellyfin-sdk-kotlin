package org.jellyfin.sdk.api.ktor

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.headers
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.takeFrom
import io.ktor.util.PlatformUtils
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.io.IOException
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.api.sockets.SocketConnection

private val logger = KotlinLogging.logger {}

/**
 * A multiplatform [SocketConnection] implementation backed by a Ktor [HttpClient] WebSocket.
 */
public class KtorSocketConnection(
	private val client: HttpClient,
	private val scope: CoroutineScope,
) : SocketConnection {
	private companion object {
		private const val INSTANCE_MESSAGE_BUFFER = 16

		/**
		 * Close code used when a connection ended without a close message.
		 */
		private const val CLOSED_ABNORMALLY: Short = 1006
	}

	private val _currentInstance = MutableStateFlow<Instance?>(null)

	@OptIn(ExperimentalCoroutinesApi::class)
	public override val state: StateFlow<SocketApiState> = _currentInstance
		.flatMapLatest { it?.state ?: flowOf(SocketApiState.Disconnected()) }
		.stateIn(scope, SharingStarted.Eagerly, SocketApiState.Disconnected())

	@OptIn(ExperimentalCoroutinesApi::class)
	override val messages: Flow<String> = _currentInstance
		.flatMapLatest { it?.messages?.receiveAsFlow() ?: emptyFlow() }
		.buffer(Channel.RENDEZVOUS)

	override suspend fun connect(
		url: String,
		clientName: String,
		clientVersion: String,
		deviceId: String,
		deviceName: String,
		accessToken: String,
		languages: List<String>,
	): Boolean {
		disconnect()

		val authorization = AuthorizationHeaderBuilder.buildHeader(
			clientName = clientName,
			clientVersion = clientVersion,
			deviceId = deviceId,
			deviceName = deviceName,
			accessToken = accessToken,
		)
		val socketUrl = createSocketUrl(url, accessToken, deviceId, includeCredentials = PlatformUtils.IS_BROWSER)

		logger.info { "Connecting to $url" }
		val instance = Instance {
			client.webSocketSession {
				this.url.takeFrom(socketUrl)

				headers {
					append(HttpHeaders.Authorization, authorization)
					append(
						HttpHeaders.UserAgent,
						"$clientName/$clientVersion via jellyfin-sdk-kotlin (Ktor)",
					)
					if (languages.isNotEmpty()) append(HttpHeaders.AcceptLanguage, languages.joinToString(","))
				}

				// A socket can be idle for longer than the timeouts used for regular requests
				if (client.pluginOrNull(HttpTimeout) != null) {
					timeout {
						requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
						socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
					}
				}
			}
		}
		_currentInstance.value = instance
		instance.start()

		// On success, wait for the public state to reflect Connected.
		// A disconnect ends the wait as soon as this instance reports it.
		combine(instance.state, state) { status, published ->
			when (status) {
				SocketApiState.Connecting -> false
				SocketApiState.Connected -> published == SocketApiState.Connected
				is SocketApiState.Disconnected -> true
			}
		}.first { it }

		return instance.state.value == SocketApiState.Connected && _currentInstance.value === instance
	}

	override suspend fun send(message: String): Boolean {
		logger.debug { "Sending (raw) message $message" }

		val instance = _currentInstance.value?.takeUnless { it.state.value is SocketApiState.Disconnected }
		if (instance == null) {
			logger.warn { "Unable to send message: there is no connection" }
			return false
		}

		return instance.send(message)
	}

	override suspend fun disconnect() {
		val instance = _currentInstance.getAndUpdate { null } ?: return
		logger.info { "Disconnecting" }
		instance.close()
	}

	/**
	 * A single connection attempt and the session resulting from it.
	 */
	private inner class Instance(
		private val openSession: suspend () -> DefaultClientWebSocketSession,
	) {
		val state = MutableStateFlow<SocketApiState>(SocketApiState.Connecting)
		val messages = Channel<String>(INSTANCE_MESSAGE_BUFFER)

		private val session = CompletableDeferred<DefaultClientWebSocketSession?>()
		private var job: Job? = null

		fun start() {
			job = scope.launch { run() }.apply {
				// Also covers the scope being cancelled before or while running
				invokeOnCompletion { finish(null) }
			}
		}

		@Suppress("TooGenericExceptionCaught")
		private suspend fun run() {
			try {
				val openedSession = openSession()
				try {
					logger.debug { "WebSocket has opened" }
					session.complete(openedSession)

					for (frame in openedSession.incoming) {
						if (frame !is Frame.Text) continue

						val text = frame.readText()
						logger.debug { "Receiving (raw) message $text" }
						messages.send(text)
						state.compareAndSet(SocketApiState.Connecting, SocketApiState.Connected)
					}

					// Must be read before closing the session, which would replace the reason
					val reason = openedSession.closeReason.await()
					logger.debug { "WebSocket has closed, reason=$reason" }
					// A connection that ends without a close message was lost, report an error so it can be reconnected
					val lost = reason == null || reason.code == CLOSED_ABNORMALLY
					finish(if (lost) IOException("WebSocket connection lost") else null)
				} finally {
					// Launched in the session because this job may already be cancelled
					openedSession.launch {
						runCatching { openedSession.close() }
							.onFailure { logger.debug(it) { "Unable to close WebSocket" } }
					}
				}
			} catch (err: Throwable) {
				// Only our own cancellation is expected, a cancelled session is a failure
				currentCoroutineContext().ensureActive()
				logger.warn(err) { "WebSocket has failed" }
				finish(err)
			}
		}

		suspend fun send(message: String): Boolean {
			// Suspends while the connection is still being opened
			val openedSession = session.await()
			if (openedSession == null) {
				logger.warn { "Unable to send message: connection failed" }
				return false
			}

			return try {
				openedSession.send(message)
				true
			} catch (@Suppress("TooGenericExceptionCaught") err: Exception) {
				// Only rethrow when the caller is cancelled, a cancelled session means the message is not sent
				currentCoroutineContext().ensureActive()
				logger.warn(err) { "Unable to send message" }
				false
			}
		}

		/**
		 * Move to the disconnected state, keeping the first reported reason.
		 */
		private fun finish(error: Throwable?) {
			state.getAndUpdate { current ->
				if (current is SocketApiState.Disconnected) current else SocketApiState.Disconnected(error)
			}
			session.complete(null)
			if (error == null) messages.close() else messages.cancel()
		}

		fun close() {
			finish(null)
			messages.cancel()
			job?.cancel()
		}
	}
}

/**
 * Create the URL to open a WebSocket for the given HTTP [url]. Ktor only upgrades connections with a WebSocket scheme.
 *
 * Browsers do not allow setting headers for a WebSocket. In that case [includeCredentials] should be set to add the
 * credentials to the query string.
 */
internal fun createSocketUrl(
	url: String,
	accessToken: String,
	deviceId: String,
	includeCredentials: Boolean,
): Url = URLBuilder(url).apply {
	protocol = if (protocol == URLProtocol.HTTPS || protocol == URLProtocol.WSS) URLProtocol.WSS else URLProtocol.WS

	if (includeCredentials) {
		parameters[ApiClient.QUERY_ACCESS_TOKEN] = accessToken
		parameters["deviceId"] = deviceId
	}
}.build()
