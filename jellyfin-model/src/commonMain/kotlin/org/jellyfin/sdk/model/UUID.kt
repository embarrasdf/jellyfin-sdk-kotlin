package org.jellyfin.sdk.model

/**
 * Universally unique identifier used throughout the Jellyfin API.
 *
 * Uses the multiplatform [kotlin.uuid.Uuid] type so the model can be shared across all targets.
 */
public typealias UUID = kotlin.uuid.Uuid
