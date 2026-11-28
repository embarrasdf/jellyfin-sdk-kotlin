package org.jellyfin.sdk.api.ktor

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.headers
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionState

private val logger = KotlinLogging.logger {}

/**
 * A multiplatform [SocketConnection] implementation backed by a Ktor [HttpClient] WebSocket.
 */
public class KtorSocketConnection(
	private val client: HttpClient,
	private val scope: CoroutineScope,
) : SocketConnection {
	private var session: DefaultClientWebSocketSession? = null
	private var readJob: Job? = null
	private val _state = MutableStateFlow<SocketConnectionState>(SocketConnectionState.Disconnected())
	public override val state: StateFlow<SocketConnectionState> = _state.asStateFlow()

	override suspend fun connect(
		url: String,
		clientName: String,
		clientVersion: String,
		deviceId: String,
		deviceName: String,
		accessToken: String,
		languages: List<String>,
	): Boolean {
		if (session != null) disconnect()

		val authorization = AuthorizationHeaderBuilder.buildHeader(
			clientName = clientName,
			clientVersion = clientVersion,
			deviceId = deviceId,
			deviceName = deviceName,
			accessToken = accessToken,
		)

		_state.value = SocketConnectionState.Connecting
		logger.info { "Connecting to $url" }

		return try {
			val newSession = client.webSocketSession(urlString = url) {
				headers {
					append(HttpHeaders.Authorization, authorization)
					append(
						HttpHeaders.UserAgent,
						"$clientName/$clientVersion via jellyfin-sdk-kotlin (Ktor)",
					)
					if (languages.isNotEmpty()) append(HttpHeaders.AcceptLanguage, languages.joinToString(","))
				}
			}
			session = newSession

			readJob = scope.launch {
				@Suppress("TooGenericExceptionCaught")
				try {
					for (frame in newSession.incoming) {
						if (frame is Frame.Text) {
							val text = frame.readText()
							logger.debug { "Receiving (raw) message $text" }
							_state.value = SocketConnectionState.Message(text)
						}
					}
					handleDisconnect(newSession, null)
				} catch (err: Exception) {
					logger.warn(err) { "WebSocket has failed" }
					handleDisconnect(newSession, err)
				}
			}

			// Wait until the first non-connect message and check if it is not disconnected
			// to ensure we have a valid connection
			state.first { it != SocketConnectionState.Connecting } !is SocketConnectionState.Disconnected
		} catch (@Suppress("TooGenericExceptionCaught") err: Exception) {
			logger.warn(err) { "Unable to connect" }
			_state.value = SocketConnectionState.Disconnected(err)
			false
		}
	}

	private fun handleDisconnect(closedSession: DefaultClientWebSocketSession, error: Throwable?) {
		logger.debug { "WebSocket has closed" }
		_state.value = SocketConnectionState.Disconnected(error)
		if (session == closedSession) session = null
	}

	override suspend fun send(message: String): Boolean {
		logger.debug { "Sending (raw) message $message" }

		val currentSession = session
		if (currentSession == null) {
			logger.warn { "Unable to send message: session is null" }
			return false
		}

		return try {
			currentSession.send(message)
			true
		} catch (@Suppress("TooGenericExceptionCaught") err: Exception) {
			logger.warn(err) { "Unable to send message" }
			false
		}
	}

	override suspend fun disconnect() {
		val currentSession = session
		if (currentSession != null) {
			logger.info { "Disconnecting" }
			readJob?.cancel()
			readJob = null
			currentSession.close()
			session = null
			_state.value = SocketConnectionState.Disconnected()
		}
	}
}
