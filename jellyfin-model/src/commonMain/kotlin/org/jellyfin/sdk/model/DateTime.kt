package org.jellyfin.sdk.model

/**
 * Date and time without a timezone used throughout the Jellyfin API.
 *
 * Uses the multiplatform [kotlinx.datetime.LocalDateTime] type so the model can be shared across all targets.
 */
public typealias DateTime = kotlinx.datetime.LocalDateTime
