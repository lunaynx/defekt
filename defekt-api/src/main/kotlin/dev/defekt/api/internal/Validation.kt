package dev.defekt.api.internal

private val identifierRegex = Regex("[a-zA-Z]+(?:[a-zA-Z0-9-]+)*[a-zA-Z0-9]")

/**
 * Validates that [id] matches the allowed rule or rule set identifier pattern.
 */
internal fun validateIdentifier(id: String) {
    require(id.matches(identifierRegex)) {
        "id '$id' must match ${identifierRegex.pattern}"
    }
}
