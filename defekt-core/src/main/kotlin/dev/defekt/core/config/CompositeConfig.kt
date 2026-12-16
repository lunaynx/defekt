package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.Notification
import dev.defekt.core.config.validation.ValidatableConfiguration
import dev.defekt.core.config.validation.validateConfig
import kotlin.reflect.KClass

/**
 * Layers [lookFirst] on top of [lookSecond] so user settings override defaults.
 */
class CompositeConfig(
    private val lookFirst: Config,
    private val lookSecond: Config,
    override val parent: Config? = null,
) : Config,
    ValidatableConfiguration {

    override fun subConfig(key: String): Config =
        CompositeConfig(lookFirst.subConfig(key), lookSecond.subConfig(key), this)

    override fun subConfigKeys(): Set<String> = lookFirst.subConfigKeys() + lookSecond.subConfigKeys()

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? =
        lookFirst.valueOrNull(key, type) ?: lookSecond.valueOrNull(key, type)

    override fun toString(): String =
        """
            CompositeConfig(
                lookFirst=${lookFirst.toString().indentLines(12).trim()},
                lookSecond=${lookSecond.toString().indentLines(12).trim()},
            )
        """.trimIndent()

    override fun validate(baseline: Config, excludePatterns: Set<Regex>): List<Notification> =
        validateConfig(lookFirst, baseline, excludePatterns) + validateConfig(lookSecond, baseline, excludePatterns)
}
