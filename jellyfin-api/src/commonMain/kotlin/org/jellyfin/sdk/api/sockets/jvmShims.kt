package org.jellyfin.sdk.api.sockets

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

// Common versions of JVM-only members used in DefaultSocketApi, so that file can stay identical to upstream's.
// On the JVM and Android the members themselves take precedence over these extensions.

@Suppress("UnusedReceiverParameter")
internal val Dispatchers.IO: CoroutineDispatcher
	get() = Default

internal fun <K, V> Map<K, V>.getOrDefault(key: K, defaultValue: V): V =
	if (containsKey(key)) getValue(key) else defaultValue
