package dev.defekt.core.config.validation

import dev.defekt.api.Config
import dev.defekt.api.ConfigValidator
import dev.defekt.api.Notification
import dev.defekt.api.RuleSetProvider
import dev.defekt.api.internal.DefaultRuleSetProvider
import dev.defekt.api.valueOrDefault

/**
 * Validates [Config] properties against [baseline], automatically excluding built-in meta-properties,
 * non-default plugin rule sets, and user-configured `config.excludes` patterns.
 */
class DefaultPropertiesConfigValidator(
    private val baseline: Config,
    private val ruleSetProviders: Collection<RuleSetProvider> = emptyList(),
) : ConfigValidator {

    override val id: String = "DefaultPropertiesConfigValidator"

    override fun validate(config: Config): Collection<Notification> {
        val pluginExcludes = ruleSetProviders
            .filter { it !is DefaultRuleSetProvider }
            .map { "${it.ruleSetId}.*".toRegex() }
        val configExcludes = config.subConfig("config")
            .valueOrDefault("excludes", emptyList<String>())
            .map { it.toRegex() }
        val patterns = buildSet {
            addAll(pluginExcludes)
            addAll(DEFAULT_PROPERTY_EXCLUDES)
            addAll(configExcludes)
        }
        return validateConfig(config, baseline, patterns)
    }
}
