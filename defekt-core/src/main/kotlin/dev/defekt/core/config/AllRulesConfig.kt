package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.Notification
import dev.defekt.core.config.validation.DeprecatedRule
import dev.defekt.core.config.validation.ValidatableConfiguration
import dev.defekt.core.config.validation.validateConfig
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * Wraps a [Config] so all non-deprecated rules default to active unless explicitly disabled.
 */
class AllRulesConfig(
    private val wrapped: Config,
    private val deprecatedRules: Set<DeprecatedRule> = emptySet(),
    override val parent: Config? = null,
    private val key: String? = null,
) : Config,
    ValidatableConfiguration {

    override fun subConfig(key: String): AllRulesConfig =
        AllRulesConfig(wrapped.subConfig(key), deprecatedRules, this, key)

    override fun subConfigKeys(): Set<String> = wrapped.subConfigKeys()

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? =
        when (key) {
            Config.ACTIVE_KEY -> type.cast(if (isDeprecated()) false else wrapped.valueOrNull(key, type) ?: true)
            else -> wrapped.valueOrNull(key, type)
        }

    override fun validate(baseline: Config, excludePatterns: Set<Regex>): List<Notification> =
        validateConfig(wrapped, baseline, excludePatterns)

    private fun isDeprecated(): Boolean =
        deprecatedRules.any { key == it.ruleName && (parent as? AllRulesConfig)?.key == it.ruleSetId }

    override fun toString(): String =
        """
            AllRulesConfig(
                wrapped=${wrapped.toString().indentLines(12).trim()},
                deprecatedRules=$deprecatedRules,
            )
        """.trimIndent()
}
