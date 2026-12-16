package dev.defekt.generator.collection

/**
 * Metadata for a single `@Configuration` property declared on a rule or rule set.
 */
data class Configuration(
    val name: String,
    val description: String,
    val defaultValue: DefaultValue,
    val deprecated: String?,
) {
    /**
     * Returns `true` when this configuration property is marked `@Deprecated`.
     */
    fun isDeprecated(): Boolean = deprecated != null
}
