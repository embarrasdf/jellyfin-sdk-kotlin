package org.jellyfin.sdk.model.serializer

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.format
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.jellyfin.sdk.model.DateTime

/**
 * The value returned by [toDateTime] when a date time string can not be parsed. The Jellyfin server
 * uses `0001-01-01T00:00:00` as its "minimum"/unset date time.
 */
private val MINIMUM_DATE_TIME: DateTime = LocalDateTime(1, 1, 1, 0, 0)

/**
 * Format a [DateTime] as an ISO-8601 offset date time string using the system default timezone.
 */
public fun DateTime.toDateTimeString(): String {
	val timeZone = TimeZone.currentSystemDefault()
	val offset = timeZone.offsetAt(toInstant(timeZone))
	return DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.format {
		setDateTime(this@toDateTimeString)
		setOffset(offset)
	}
}

/**
 * Parse an ISO-8601 offset date time string into a [DateTime] using the system default timezone.
 * Returns the minimum date time when the input can not be parsed (e.g. the server's unset value
 * `0001-01-01T00:00:00`, which has no offset).
 */
@Suppress("SwallowedException")
public fun String.toDateTime(): DateTime = try {
	Instant.parse(this).toLocalDateTime(TimeZone.currentSystemDefault())
} catch (err: IllegalArgumentException) {
	MINIMUM_DATE_TIME
}

public class DateTimeSerializer : KSerializer<DateTime> {
	override val descriptor: SerialDescriptor =
		PrimitiveSerialDescriptor("org.jellyfin.LocalDateTime", PrimitiveKind.STRING)

	override fun deserialize(decoder: Decoder): DateTime = decoder.decodeString().toDateTime()

	override fun serialize(encoder: Encoder, value: DateTime): Unit = encoder.encodeString(value.toDateTimeString())
}
