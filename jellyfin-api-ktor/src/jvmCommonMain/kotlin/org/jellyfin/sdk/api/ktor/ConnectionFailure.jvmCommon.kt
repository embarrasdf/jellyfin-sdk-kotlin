package org.jellyfin.sdk.api.ktor

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.security.GeneralSecurityException
import javax.net.ssl.SSLException

internal actual fun Throwable.getConnectionFailure(): ConnectionFailure? = causes.firstNotNullOfOrNull { err ->
	when (err) {
		is SSLException,
		is GeneralSecurityException -> ConnectionFailure.Insecure

		is ConnectException,
		is NoRouteToHostException,
		is UnknownHostException,
		is UnresolvedAddressException -> ConnectionFailure.Unreachable

		else -> null
	}
}
