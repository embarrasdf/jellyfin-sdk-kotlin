package org.jellyfin.sdk.model.serializer

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.jellyfin.sdk.model.UUID
import kotlin.uuid.Uuid

/**
 * Convert string to UUID. Accepts simple (unhyphenated) and hyphenated notations.
 * @throws IllegalArgumentException if string is not a valid UUID.
 */
public fun String.toUUID(): UUID = if (contains('-')) Uuid.parse(this) else Uuid.parseHex(this)

/**
 * Convert string to UUID or null if the string is not an UUID.
 */
@Suppress("SwallowedException")
public fun String.toUUIDOrNull(): UUID? = try {
	toUUID()
} catch (err: IllegalArgumentException) {
	null
}

public class UUIDSerializer : KSerializer<UUID> {
	override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("org.jellyfin.UUID", PrimitiveKind.STRING)

	override fun deserialize(decoder: Decoder): UUID = decoder.decodeString().toUUID()

	override fun serialize(encoder: Encoder, value: UUID) {
		encoder.encodeString(value.toString())
	}
}
