package org.jellyfin.sdk.api.client.util

import org.jellyfin.sdk.api.client.exception.MissingPathVariableException
import org.jellyfin.sdk.api.client.util.UrlBuilder.buildPath
import org.jellyfin.sdk.model.DateTime
import org.jellyfin.sdk.model.serializer.toDateTimeString

public object UrlBuilder {
	private const val TOKEN_SEPARATOR: Char = '/'
	private const val TOKEN_BRACKET_OPEN: Char = '{'
	private const val TOKEN_BRACKET_CLOSE: Char = '}'
	private val BASE_URL_REGEX = Regex("^https?://[^/?#\\s]+", RegexOption.IGNORE_CASE)

	/**
	 * Create a complete url based on the [baseUrl] and given parameters.
	 * Uses [buildPath] to create the path from the [pathTemplate] and [pathParameters].
	 * @throws IllegalArgumentException if [baseUrl] is not an http or https URL.
	 */
	public fun buildUrl(
		baseUrl: String,
		pathTemplate: String = "/",
		pathParameters: Map<String, Any?> = mapOf(),
		queryParameters: Map<String, Any?> = mapOf(),
		ignorePathParameters: Boolean = false,
	): String {
		require(BASE_URL_REGEX.containsMatchIn(baseUrl)) { "Expected an http or https URL with a host but got $baseUrl" }

		// Replace path variables
		val (path, pathQuerystring) = buildPath(
			pathTemplate,
			pathParameters,
			ignorePathParameters
		).extractQuerystring()

		// Assign path making sure to remove duplicated slashes between the base and appended path
		val fullPath = "${baseUrl.trimEnd(TOKEN_SEPARATOR)}$TOKEN_SEPARATOR${path.trimStart(TOKEN_SEPARATOR)}"
			.encodePathComponent()

		// Collect the query string from the path template and the query parameters
		val queryParts = mutableListOf<String>()
		if (!pathQuerystring.isNullOrEmpty()) queryParts += pathQuerystring

		queryParameters
			.filterNot { it.value == null }
			.forEach { (key, rawValue) ->
				// Determine values
				val values = when (rawValue) {
					is Collection<*> -> rawValue
					else -> listOfNotNull(rawValue)
				}

				// Add values
				for (value in values) {
					val stringValue = when (value) {
						is DateTime -> value.toDateTimeString()
						else -> value.toString()
					}

					queryParts += "${key.encodeURLQueryComponent()}=${stringValue.encodeURLQueryComponent()}"
				}
			}

		return if (queryParts.isEmpty()) fullPath else "$fullPath?${queryParts.joinToString("&")}"
	}

	public fun buildPath(
		template: String,
		parameters: Map<String, Any?>,
		ignorePathParameters: Boolean = false,
	): String = buildString {
		var lastStart = -1
		var lastEnd = -1

		for (i in template.indices) {
			when (template[i]) {
				TOKEN_SEPARATOR -> {
					check(lastStart < 0) {
						"Unclosed path variable ${template.substring(lastStart, i)} in path $template"
					}

					// Append content from last path variable or slash up to here, eliminating duplicate slashes
					val content = template.substring(lastEnd + 1, i + 1)
					if (content != TOKEN_SEPARATOR.toString() || (isNotEmpty() && lastOrNull() != TOKEN_SEPARATOR)) {
						append(content)
					}

					lastEnd = i
				}

				TOKEN_BRACKET_OPEN -> {
					// Don't do anything when ignorePathParameters is set
					if (ignorePathParameters) continue

					check(lastStart < 0) {
						"Nested path variable at $i in path $template"
					}

					// Append content from last path variable end up to here
					append(template.substring(lastEnd + 1, i))

					// Set path variable start index (exclude opening brace)
					lastStart = i + 1
				}

				TOKEN_BRACKET_CLOSE -> {
					// Don't do anything when ignorePathParameters is set
					if (ignorePathParameters) continue

					check(lastStart >= 0) {
						"End of path variable without start at $i in path $template"
					}
					lastEnd = i

					// Get path variable key
					val name = template.substring(lastStart, lastEnd)

					// Check if key is set
					if (!parameters.containsKey(name)) throw MissingPathVariableException(name, template)

					// Get value of path variable
					val value = parameters[name]

					// Don't encode null values
					if (value != null) {
						append(value.toString().encodeURLPart())
					}

					// Close path variable
					lastStart = -1
				}
			}
		}

		// Check for unclosed path variable
		check(lastStart < 0) {
			"Unclosed path variable ${template.substring(lastStart)} in path $template"
		}

		// Append rest of path to result (can be empty)
		append(template.substring(lastEnd + 1))
	}
}

@Suppress("NOTHING_TO_INLINE")
public inline fun String.buildPath(parameters: Map<String, Any?>): String = UrlBuilder.buildPath(this, parameters)
