package org.jellyfin.sdk.api.ktor

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.timeout
import io.ktor.client.request.headers
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.util.toMap
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.sockets.DefaultSocketApi
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.FileInfo
import io.ktor.http.HttpMethod as KtorHttpMethod

private val logger = KotlinLogging.logger {}

/**
 * A multiplatform [ApiClient] implementation backed by a Ktor [HttpClient].
 *
 * The [client] can be shared between many [KtorApiClient] instances: the base URL, access token, [ClientInfo] and
 * [DeviceInfo] are stored in this instance and sent as headers with each request. The timeouts from
 * [httpClientOptions] are applied per request when the [HttpTimeout] plugin is installed on the [client].
 *
 * This class does not own the [client] and never closes it. Use [KtorClientFactory] to create instances.
 */
@Suppress("LongParameterList")
public class KtorApiClient(
	private val client: HttpClient,
	initialBaseUrl: String?,
	initialAccessToken: String?,
	initialClientInfo: ClientInfo,
	initialDeviceInfo: DeviceInfo,
	override val httpClientOptions: HttpClientOptions,
	private val socketConnectionFactory: SocketConnectionFactory,
) : ApiClient() {
	public override var baseUrl: String? = initialBaseUrl
		private set
	public override var accessToken: String? = initialAccessToken
		private set
	public override var clientInfo: ClientInfo = initialClientInfo
		private set
	public override var deviceInfo: DeviceInfo = initialDeviceInfo
		private set

	private val _webSocket = lazy {
		DefaultSocketApi(this, httpClientOptions.socketReconnectPolicy, socketConnectionFactory)
	}

	override val webSocket: SocketApi by _webSocket

	private val hasTimeoutPlugin by lazy { client.pluginOrNull(HttpTimeout) != null }

	override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) {
		this.baseUrl = baseUrl
		this.accessToken = accessToken
		this.clientInfo = clientInfo
		this.deviceInfo = deviceInfo

		// Notify websocket only if initialized
		if (_webSocket.isInitialized()) {
			_webSocket.value.notifyApiClientUpdate()
		}
	}

	@Suppress("ThrowsCount")
	override suspend fun request(
		method: HttpMethod,
		pathTemplate: String,
		pathParameters: Map<String, Any?>,
		queryParameters: Map<String, Any?>,
		requestBody: Any?,
	): RawResponse {
		val url = createUrl(pathTemplate, pathParameters, queryParameters)

		// Log HTTP call with access token removed
		logger.info {
			val safeUrl = accessToken?.let { url.replace(it, "******") } ?: url
			"$method $safeUrl"
		}

		val authorization = AuthorizationHeaderBuilder.buildHeader(
			clientName = clientInfo.name,
			clientVersion = clientInfo.version,
			deviceId = deviceInfo.id,
			deviceName = deviceInfo.name,
			accessToken = accessToken,
		)

		try {
			val response = client.request(url) {
				this.method = method.toKtorMethod()

				if (hasTimeoutPlugin) {
					timeout {
						requestTimeoutMillis = httpClientOptions.requestTimeout.inWholeMilliseconds
						connectTimeoutMillis = httpClientOptions.connectTimeout.inWholeMilliseconds
						socketTimeoutMillis = httpClientOptions.socketTimeout.inWholeMilliseconds
					}
				}

				headers {
					append(HttpHeaders.Accept, HEADER_ACCEPT)
					append(HttpHeaders.Authorization, authorization)
					append(
						HttpHeaders.UserAgent,
						"${clientInfo.name}/${clientInfo.version} via jellyfin-sdk-kotlin (Ktor)",
					)
					if (deviceInfo.languages.isNotEmpty()) {
						append(HttpHeaders.AcceptLanguage, deviceInfo.languages.joinToString(","))
					}
				}

				if (method == HttpMethod.POST) applyRequestBody(requestBody)
			}

			if (!response.status.isSuccess()) throw InvalidStatusException(response.status.value)

			return RawResponse(response.readRawBytes(), response.status.value, response.headers.toMap())
		} catch (err: HttpRequestTimeoutException) {
			logger.debug(err) { "Request timed out" }
			throw TimeoutException("Request timed out", err)
		} catch (err: ConnectTimeoutException) {
			logger.debug(err) { "Connection timed out" }
			throw TimeoutException("Connection timed out", err)
		} catch (err: SocketTimeoutException) {
			logger.debug(err) { "Socket timed out" }
			throw TimeoutException("Socket timed out", err)
		} catch (err: SerializationException) {
			logger.error(err) { "Serialization failed" }
			throw InvalidContentException("Serialization failed", err)
		} catch (err: ApiClientException) {
			// Pass through exceptions thrown above (e.g. InvalidStatusException)
			throw err
		} catch (err: CancellationException) {
			throw err
		} catch (@Suppress("TooGenericExceptionCaught") err: Throwable) {
			// The JS engine reports failed requests as kotlin.Error, so this can't be limited to Exception
			throw mapFailure(err)
		}
	}

	private fun mapFailure(err: Throwable): Throwable = when (err.getConnectionFailure()) {
		ConnectionFailure.Unreachable -> {
			logger.debug(err) { "Connection failed" }
			TimeoutException("Connection failed", err)
		}

		ConnectionFailure.Insecure -> {
			logger.error(err) { "Unknown SSL error occurred" }
			SecureConnectionException("Unknown SSL error occurred", err)
		}

		null -> {
			logger.error(err) { "Unknown error occurred!" }
			// Do not wrap fatal errors
			if (err is Exception) ApiClientException("Unknown error occurred!", err) else err
		}
	}

	private fun io.ktor.client.request.HttpRequestBuilder.applyRequestBody(requestBody: Any?) {
		when (requestBody) {
			// String content
			is String -> {
				setBody(requestBody)
				contentType(ContentType.Text.Plain)
			}
			// File content
			is FileInfo -> {
				setBody(requestBody.content)
				contentType(ContentType.parse(requestBody.mediaType))
			}
			// Binary content
			is ByteArray -> {
				setBody(requestBody)
				contentType(ContentType.Application.OctetStream)
			}
			// Json content
			else -> {
				val json = ApiSerializer.encodeRequestBody(requestBody)
				if (json != null) {
					setBody(json)
					contentType(ContentType.Application.Json)
				} else {
					setBody(ByteArray(0))
				}
			}
		}
	}

	private fun HttpMethod.toKtorMethod(): KtorHttpMethod = when (this) {
		HttpMethod.GET -> KtorHttpMethod.Get
		HttpMethod.POST -> KtorHttpMethod.Post
		HttpMethod.DELETE -> KtorHttpMethod.Delete
	}
}
