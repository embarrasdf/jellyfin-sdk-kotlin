package org.jellyfin.sdk.api.ktor

/**
 * Messages of the errors thrown by Ktor when a fetch fails. The types differ between JS and Wasm.
 */
private val FETCH_ERRORS = arrayOf("Fail to fetch", "Error from javascript")

/**
 * Browsers intentionally hide why a request failed, so certificate and CORS issues are also reported as unreachable.
 */
internal actual fun Throwable.getConnectionFailure(): ConnectionFailure? = when {
	causes.any { err -> FETCH_ERRORS.any { err.message?.startsWith(it) == true } } -> ConnectionFailure.Unreachable
	else -> null
}
