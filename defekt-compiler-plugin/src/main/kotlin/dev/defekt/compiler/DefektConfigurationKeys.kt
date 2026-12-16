package dev.defekt.compiler

import dev.defekt.api.Rule
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.Suppressor
import org.jetbrains.kotlin.config.CompilerConfigurationKey

/**
 * Compiler configuration keys populated by [DefektCommandLineProcessor] and consumed by
 * [DefektCompilerPluginRegistrar].
 */
object DefektConfigurationKeys {
    const val PLUGIN_ID: String = "dev.defekt"

    val ENABLED: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.enabled")

    val CONFIG_PATHS: CompilerConfigurationKey<List<String>> =
        CompilerConfigurationKey.create("defekt.config")

    val BUILD_UPON_DEFAULT_CONFIG: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.buildUponDefaultConfig")

    val ALL_RULES: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.allRules")

    val BASELINE_PATH: CompilerConfigurationKey<String> =
        CompilerConfigurationKey.create("defekt.baseline")

    val FINDINGS_DIR: CompilerConfigurationKey<String> =
        CompilerConfigurationKey.create("defekt.findingsDir")

    val BASE_PATH: CompilerConfigurationKey<String> =
        CompilerConfigurationKey.create("defekt.basePath")

    val ERROR_RULES: CompilerConfigurationKey<List<String>> =
        CompilerConfigurationKey.create("defekt.error")

    val WARNING_RULES: CompilerConfigurationKey<List<String>> =
        CompilerConfigurationKey.create("defekt.warning")

    val INFO_RULES: CompilerConfigurationKey<List<String>> =
        CompilerConfigurationKey.create("defekt.info")

    val DISABLED_RULES: CompilerConfigurationKey<List<String>> =
        CompilerConfigurationKey.create("defekt.disable")

    val ALL_ERRORS: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.allErrors")

    val IGNORE_FAILURES: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.ignoreFailures")

    val DEBUG: CompilerConfigurationKey<Boolean> =
        CompilerConfigurationKey.create("defekt.debug")

    val RULE_SET_PROVIDERS: CompilerConfigurationKey<List<RuleSetProvider>> =
        CompilerConfigurationKey.create("defekt.ruleSetProviders")

    val SUPPRESSOR_PROVIDER: CompilerConfigurationKey<(Rule) -> List<Suppressor>> =
        CompilerConfigurationKey.create("defekt.suppressorProvider")
}
