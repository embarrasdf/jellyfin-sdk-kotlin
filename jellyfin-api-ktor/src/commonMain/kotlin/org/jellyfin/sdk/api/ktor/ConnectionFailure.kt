package org.jellyfin.sdk.api.ktor

/**
 * Reasons for a request to fail before a response is received, excluding timeouts.
 */
internal enum class ConnectionFailure {
	/**
	 * The host could not be found or did not accept the connection.
	 */
	Unreachable,

	/**
	 * A secure connection could not be established.
	 */
	Insecure,
}

/**
 * Get the [ConnectionFailure] for an exception thrown by the Ktor engine or null if it has a different cause. Ktor does
 * not have common exceptions for these failures.
 */
internal expect fun Throwable.getConnectionFailure(): ConnectionFailure?

internal val Throwable.causes: Sequence<Throwable>
	get() = generateSequence(this) { it.cause }.take(MAX_CAUSES)

/**
 * Limits the search in case of a circular cause.
 */
private const val MAX_CAUSES = 10
