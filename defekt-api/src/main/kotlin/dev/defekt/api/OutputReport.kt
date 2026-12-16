package dev.defekt.api

/**
 * Translates analysis issues into a formatted report string such as SARIF.
 */
abstract class OutputReport {

    /**
     * Unique identifier for this report format.
     */
    abstract val id: String

    /**
     * Renders [issues] and optional [rules] metadata into a formatted string, or `null` to omit output.
     */
    abstract fun render(issues: List<Issue>, rules: List<RuleInstance> = emptyList()): String?
}
