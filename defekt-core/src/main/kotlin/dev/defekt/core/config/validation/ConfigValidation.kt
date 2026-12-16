package dev.defekt.core.config.validation

import dev.defekt.api.Config
import dev.defekt.api.ConfigValidator
import dev.defekt.api.Notification
import dev.defekt.api.Notification.Level
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.valueOrDefault
import dev.defekt.core.config.InvalidConfig
import dev.defekt.core.config.YamlConfig

/**
 * Standard meta-properties permitted on rule sets and rules even when omitted from the default YAML config.
 */
val DEFAULT_PROPERTY_EXCLUDES: Set<Regex> = setOf(
    ".*>excludes",
    ".*>includes",
    ".*>active",
    ".*>.*>excludes",
    ".*>.*>includes",
    ".*>.*>active",
    ".*>severity",
    ".*>.*>aliases",
    ".*>.*>severity",
    ".*>.*>ignoreAnnotated",
    ".*>.*>ignoreFunction",
).map { it.toRegex() }.toSet()

/**
 * Validates [config] against [baseline] using [additionalValidators] plus [DefaultPropertiesConfigValidator].
 *
 * Throws [InvalidConfig] if any error-level [Notification] is produced.
 */
fun checkConfiguration(
    config: Config,
    baseline: Config,
    ruleSetProviders: Collection<RuleSetProvider> = emptyList(),
    additionalValidators: Collection<ConfigValidator> = emptyList(),
    shouldValidate: Boolean? = null,
    onNotification: (Notification) -> Unit = {},
): List<Notification> {
    val enabled = shouldValidate ?: config.subConfig("config").valueOrDefault("validation", true)
    if (!enabled) {
        return emptyList()
    }
    val validators = additionalValidators + DefaultPropertiesConfigValidator(baseline, ruleSetProviders)
    val notifications = validators.flatMap { it.validate(config) }
    notifications.forEach(onNotification)
    val errors = notifications.filter { it.level == Level.Error }
    if (errors.isNotEmpty()) {
        val separator = System.lineSeparator()
        val problems = notifications.joinToString(separator) { "\t- ${it.level}: ${it.message}" }
        val propsWord = if (errors.size == 1) "property" else "properties"
        throw InvalidConfig("Run failed with ${errors.size} invalid config $propsWord.$separator$problems")
    }
    return notifications
}

/**
 * Validates [config] against [baseline], ignoring paths matching [excludePatterns].
 */
fun validateConfig(
    config: Config,
    baseline: Config,
    excludePatterns: Set<Regex> = DEFAULT_PROPERTY_EXCLUDES,
    deprecatedProperties: Set<DeprecatedProperty> = loadDeprecations().filterIsInstance<DeprecatedProperty>().toSet(),
    ruleSetIds: List<RuleSetId>? = null,
): List<Notification> {
    require(baseline != Config.empty) { "Cannot validate configuration based on an empty baseline config." }
    require(baseline is YamlConfig) {
        val yamlConfigClass = YamlConfig::class.simpleName
        val actualClass = baseline.javaClass.simpleName
        "Only supported baseline config is the $yamlConfigClass. Actual type is $actualClass"
    }

    if (config == Config.empty) {
        return emptyList()
    }

    return when (config) {
        is YamlConfig -> validateYamlConfig(config, baseline, excludePatterns, deprecatedProperties, ruleSetIds)
        is ValidatableConfiguration -> config.validate(baseline, excludePatterns)
        else -> error("Unsupported config type for validation: '${config::class}'.")
    }
}

private fun validateYamlConfig(
    configToValidate: YamlConfig,
    baseline: YamlConfig,
    excludePatterns: Set<Regex>,
    deprecatedProperties: Set<DeprecatedProperty>,
    ruleSetIds: List<RuleSetId>?,
): List<Notification> {
    val warningsAsErrors = configToValidate
        .subConfig("config")
        .valueOrDefault("warningsAsErrors", false)

    val missingRulesValidator = if (ruleSetIds != null) {
        MissingRulesConfigValidator(baseline, excludePatterns, ruleSetIds)
    } else {
        MissingRulesConfigValidator(baseline, excludePatterns)
    }

    val validators: List<ConfigValidator> = listOf(
        InvalidPropertiesConfigValidator(baseline, deprecatedProperties, excludePatterns),
        DeprecatedPropertiesConfigValidator(deprecatedProperties),
        missingRulesValidator,
    )

    return validators
        .flatMap { it.validate(configToValidate) }
        .map { notification ->
            if (warningsAsErrors && notification.level == Level.Warning) {
                Notification(notification.message, Level.Error)
            } else {
                notification
            }
        }
}
