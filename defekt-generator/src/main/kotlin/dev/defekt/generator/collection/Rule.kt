package dev.defekt.generator.collection

/**
 * Extracted documentation and configuration metadata for a single defekt rule.
 */
data class Rule(
    val name: String,
    val description: String,
    val nonCompliantCodeExample: String,
    val compliantCodeExample: String,
    val defaultActivationStatus: DefaultActivationStatus,
    val aliases: List<String>,
    val parent: String,
    val configurations: List<Configuration> = emptyList(),
    val deprecationMessage: String? = null,
) {
    /**
     * Returns `true` when this rule is marked `@Deprecated`.
     */
    fun isDeprecated(): Boolean = deprecationMessage != null
}
