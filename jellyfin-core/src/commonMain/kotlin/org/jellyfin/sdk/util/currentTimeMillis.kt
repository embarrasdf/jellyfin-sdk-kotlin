package org.jellyfin.sdk.util

import kotlinx.datetime.Clock

internal fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()
