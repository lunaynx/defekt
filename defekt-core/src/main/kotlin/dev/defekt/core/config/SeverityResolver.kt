package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.Severity
import dev.defekt.api.valueOrNull

/**
 * Resolves the effective [Severity] for a rule using Error Prone style precedence:
 * CLI/Gradle override > rule YAML `severity` > rule set YAML `severity` > default [Severity.Warning].
 *
 * When [allErrors] is enabled, non-error severities are promoted to [Severity.Error].
 * When [ignoreFailures] is enabled, [Severity.Error] is downgraded to [Severity.Warning] so compilation succeeds.
 */
class SeverityResolver(
    private val cliOverrides: Map<String, Severity> = emptyMap(),
    private val allErrors: Boolean = false,
    private val ignoreFailures: Boolean = false,
    private val defaultSeverity: Severity = Severity.Warning,
) {

    /**
     * Resolves the effective [Severity] for [ruleId] configured by [ruleConfig].
     */
    fun resolve(ruleId: String, ruleConfig: Config): Severity {
        val configured = findCliOverride(ruleId)
            ?: ruleConfig.valueOrNull<String>(Config.SEVERITY_KEY)?.let(::parseSeverity)
            ?: ruleConfig.parent?.valueOrNull<String>(Config.SEVERITY_KEY)?.let(::parseSeverity)
            ?: defaultSeverity

        val afterAllErrors = if (allErrors) Severity.Error else configured
        return if (ignoreFailures && afterAllErrors == Severity.Error) Severity.Warning else afterAllErrors
    }

    private fun findCliOverride(ruleId: String): Severity? =
        cliOverrides[ruleId]
            ?: cliOverrides.entries.firstOrNull { (key, _) -> key.equals(ruleId, ignoreCase = true) }?.value

    companion object {

        /**
         * Parses a case-insensitive severity name into [Severity].
         */
        fun parseSeverity(value: String): Severity {
            val lowercase = value.lowercase()
            return Severity.entries.find { it.name.lowercase() == lowercase }
                ?: error("'$value' is not a valid Severity. Allowed values are ${Severity.entries}.")
        }
    }
}
