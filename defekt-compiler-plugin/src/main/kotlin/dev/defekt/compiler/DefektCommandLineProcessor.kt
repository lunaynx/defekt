package dev.defekt.compiler

import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CliOptionProcessingException
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration

/**
 * Parses `-P plugin:dev.defekt:<option>=<value>` compiler plugin options into [CompilerConfiguration].
 */
// CommandLineProcessor is annotated with ExperimentalCompilerApi in kotlin-compiler-embeddable
@OptIn(ExperimentalCompilerApi::class)
class DefektCommandLineProcessor : CommandLineProcessor {

    override val pluginId: String = DefektConfigurationKeys.PLUGIN_ID

    override val pluginOptions: Collection<AbstractCliOption> = listOf(
        OPTION_ENABLED,
        OPTION_CONFIG,
        OPTION_BUILD_UPON_DEFAULT_CONFIG,
        OPTION_ALL_RULES,
        OPTION_BASELINE,
        OPTION_FINDINGS_DIR,
        OPTION_BASE_PATH,
        OPTION_ERROR,
        OPTION_WARNING,
        OPTION_INFO,
        OPTION_DISABLE,
        OPTION_ALL_ERRORS,
        OPTION_IGNORE_FAILURES,
        OPTION_DEBUG,
    )

    override fun processOption(
        option: AbstractCliOption,
        value: String,
        configuration: CompilerConfiguration,
    ) {
        when (option.optionName) {
            OPTION_ENABLED.optionName ->
                configuration.put(DefektConfigurationKeys.ENABLED, parseBoolean(option, value))
            OPTION_CONFIG.optionName ->
                configuration.appendList(DefektConfigurationKeys.CONFIG_PATHS, value)
            OPTION_BUILD_UPON_DEFAULT_CONFIG.optionName ->
                configuration.put(DefektConfigurationKeys.BUILD_UPON_DEFAULT_CONFIG, parseBoolean(option, value))
            OPTION_ALL_RULES.optionName ->
                configuration.put(DefektConfigurationKeys.ALL_RULES, parseBoolean(option, value))
            OPTION_BASELINE.optionName ->
                configuration.put(DefektConfigurationKeys.BASELINE_PATH, value)
            OPTION_FINDINGS_DIR.optionName ->
                configuration.put(DefektConfigurationKeys.FINDINGS_DIR, value)
            OPTION_BASE_PATH.optionName ->
                configuration.put(DefektConfigurationKeys.BASE_PATH, value)
            OPTION_ERROR.optionName ->
                configuration.appendList(DefektConfigurationKeys.ERROR_RULES, value)
            OPTION_WARNING.optionName ->
                configuration.appendList(DefektConfigurationKeys.WARNING_RULES, value)
            OPTION_INFO.optionName ->
                configuration.appendList(DefektConfigurationKeys.INFO_RULES, value)
            OPTION_DISABLE.optionName ->
                configuration.appendList(DefektConfigurationKeys.DISABLED_RULES, value)
            OPTION_ALL_ERRORS.optionName ->
                configuration.put(DefektConfigurationKeys.ALL_ERRORS, parseBoolean(option, value))
            OPTION_IGNORE_FAILURES.optionName ->
                configuration.put(DefektConfigurationKeys.IGNORE_FAILURES, parseBoolean(option, value))
            OPTION_DEBUG.optionName ->
                configuration.put(DefektConfigurationKeys.DEBUG, parseBoolean(option, value))
            else -> throw CliOptionProcessingException("Unknown defekt plugin option: ${option.optionName}")
        }
    }

    private fun parseBoolean(option: AbstractCliOption, value: String): Boolean =
        value.toBooleanStrictOrNull()
            ?: throw CliOptionProcessingException(
                "Invalid boolean value '$value' for defekt option '${option.optionName}'."
            )

    companion object {
        val OPTION_ENABLED: CliOption = CliOption(
            optionName = "enabled",
            valueDescription = "<true|false>",
            description = "Enable or disable defekt analysis during compilation.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_CONFIG: CliOption = CliOption(
            optionName = "config",
            valueDescription = "<path>",
            description = "Absolute path to a defekt YAML configuration file.",
            required = false,
            allowMultipleOccurrences = true,
        )

        val OPTION_BUILD_UPON_DEFAULT_CONFIG: CliOption = CliOption(
            optionName = "buildUponDefaultConfig",
            valueDescription = "<true|false>",
            description = "Layer user YAML configuration files on top of the default defekt configuration.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_ALL_RULES: CliOption = CliOption(
            optionName = "allRules",
            valueDescription = "<true|false>",
            description = "Activate all non-deprecated rules unless explicitly disabled.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_BASELINE: CliOption = CliOption(
            optionName = "baseline",
            valueDescription = "<path>",
            description = "Absolute path to an XML baseline file.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_FINDINGS_DIR: CliOption = CliOption(
            optionName = "findingsDir",
            valueDescription = "<path>",
            description = "Absolute path to the per-compilation findings output directory.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_BASE_PATH: CliOption = CliOption(
            optionName = "basePath",
            valueDescription = "<path>",
            description = "Absolute path to the project root used for relative paths and filters.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_ERROR: CliOption = CliOption(
            optionName = "error",
            valueDescription = "<rule-or-ruleset>",
            description = "Promote a rule or rule set to compiler error severity.",
            required = false,
            allowMultipleOccurrences = true,
        )

        val OPTION_WARNING: CliOption = CliOption(
            optionName = "warning",
            valueDescription = "<rule-or-ruleset>",
            description = "Set a rule or rule set to compiler warning severity.",
            required = false,
            allowMultipleOccurrences = true,
        )

        val OPTION_INFO: CliOption = CliOption(
            optionName = "info",
            valueDescription = "<rule-or-ruleset>",
            description = "Set a rule or rule set to compiler info severity.",
            required = false,
            allowMultipleOccurrences = true,
        )

        val OPTION_DISABLE: CliOption = CliOption(
            optionName = "disable",
            valueDescription = "<rule-or-ruleset>",
            description = "Disable a rule or rule set.",
            required = false,
            allowMultipleOccurrences = true,
        )

        val OPTION_ALL_ERRORS: CliOption = CliOption(
            optionName = "allErrors",
            valueDescription = "<true|false>",
            description = "Promote all active rules to compiler error severity.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_IGNORE_FAILURES: CliOption = CliOption(
            optionName = "ignoreFailures",
            valueDescription = "<true|false>",
            description = "Downgrade promoted errors to warnings so compilation can succeed.",
            required = false,
            allowMultipleOccurrences = false,
        )

        val OPTION_DEBUG: CliOption = CliOption(
            optionName = "debug",
            valueDescription = "<true|false>",
            description = "Enable verbose debug diagnostics for defekt.",
            required = false,
            allowMultipleOccurrences = false,
        )
    }
}
