package dev.defekt.generator.collection

import dev.defekt.generator.collection.exception.InvalidDocumentationException

/**
 * Represents whether a rule or rule set is active by default.
 */
sealed interface DefaultActivationStatus {
    val active: Boolean
}

/**
 * Indicates that a rule or rule set is inactive unless explicitly enabled.
 */
data object Inactive : DefaultActivationStatus {
    override val active: Boolean = false
}

/**
 * Indicates that a rule or rule set is active by default since semantic version [since].
 */
data class Active(val since: String) : DefaultActivationStatus {
    override val active: Boolean = true

    init {
        if (!since.matches(SEMANTIC_VERSION_PATTERN)) {
            throw InvalidDocumentationException(
                "'$since' must match the semantic version pattern <major>.<minor>.<patch>"
            )
        }
    }

    companion object {
        private val SEMANTIC_VERSION_PATTERN = """^\d+\.\d+\.\d+$""".toRegex()
    }
}
