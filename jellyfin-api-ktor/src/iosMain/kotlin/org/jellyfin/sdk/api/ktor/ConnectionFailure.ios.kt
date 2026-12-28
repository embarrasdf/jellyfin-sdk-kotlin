package org.jellyfin.sdk.api.ktor

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSURLErrorAppTransportSecurityRequiresSecureConnection
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorClientCertificateRejected
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorSecureConnectionFailed
import platform.Foundation.NSURLErrorServerCertificateHasBadDate
import platform.Foundation.NSURLErrorServerCertificateHasUnknownRoot
import platform.Foundation.NSURLErrorServerCertificateNotYetValid
import platform.Foundation.NSURLErrorServerCertificateUntrusted

internal actual fun Throwable.getConnectionFailure(): ConnectionFailure? = causes
	.filterIsInstance<DarwinHttpRequestException>()
	.firstOrNull { it.origin.domain == NSURLErrorDomain }
	?.let { err ->
		when (err.origin.code) {
			NSURLErrorCannotFindHost,
			NSURLErrorCannotConnectToHost,
			NSURLErrorDNSLookupFailed,
			NSURLErrorNetworkConnectionLost,
			NSURLErrorNotConnectedToInternet -> ConnectionFailure.Unreachable

			NSURLErrorAppTransportSecurityRequiresSecureConnection,
			NSURLErrorClientCertificateRejected,
			NSURLErrorClientCertificateRequired,
			NSURLErrorSecureConnectionFailed,
			NSURLErrorServerCertificateHasBadDate,
			NSURLErrorServerCertificateHasUnknownRoot,
			NSURLErrorServerCertificateNotYetValid,
			NSURLErrorServerCertificateUntrusted -> ConnectionFailure.Insecure

			else -> null
		}
	}
