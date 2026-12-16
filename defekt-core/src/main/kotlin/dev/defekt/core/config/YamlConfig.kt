package dev.defekt.core.config

import dev.defekt.api.Config
import dev.defekt.api.Notification
import dev.defekt.core.config.validation.ValidatableConfiguration
import dev.defekt.core.config.validation.validateConfig
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.io.Reader
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * [Config] implementation backed by a parsed YAML map.
 */
class YamlConfig internal constructor(
    val properties: Map<String, Any>,
    val parentPath: String?,
    override val parent: Config?,
) : Config,
    ValidatableConfiguration {

    override fun subConfig(key: String): YamlConfig {
        val raw = properties[key] ?: emptyMap<String, Any>()
        // nested yaml sections are validated as Map<String, Any> by snakeyaml loader
        @Suppress("UNCHECKED_CAST")
        val subProperties = raw as? Map<String, Any>
            ?: throw IllegalArgumentException(
                """Value "$raw" set for config section "${keySequence(key)}" is not a YAML mapping."""
            )
        return YamlConfig(subProperties, keySequence(key), this)
    }

    override fun subConfigKeys(): Set<String> = properties.keys

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? {
        val value = properties[key] ?: return null
        val parsedValue = when (type) {
            Long::class if value is Int -> value.toLong()
            Float::class if (value is Int || value is Long || value is Double) -> value.toFloat()
            Double::class if (value is Int || value is Long || value is Float) -> value.toDouble()
            else -> value
        }
        return try {
            type.cast(parsedValue)
        } catch (cce: ClassCastException) {
            throw IllegalArgumentException(
                """Value "$value" set for config parameter "${keySequence(key)}" is not of required type """ +
                    "`${type.qualifiedName}`",
                cce,
            )
        }
    }

    override fun toString(): String =
        """
            YamlConfig(
                ${properties.toPrettyString(recursive = 1).indentLines(12).trim()},
            )
        """.trimIndent()

    override fun validate(baseline: Config, excludePatterns: Set<Regex>): List<Notification> =
        validateConfig(this, baseline, excludePatterns)

    companion object {
        // limit yaml document size to 100 kb
        private const val YAML_DOC_LIMIT = 102_400

        // limit collection aliases to guard against yaml bombs
        private const val ALIASES_LIMIT = 100

        /**
         * Parses a [YamlConfig] from [reader] and closes it when done.
         */
        fun load(reader: Reader): YamlConfig =
            reader.buffered().use { bufferedReader ->
                val map: Map<*, *>? = try {
                    createYamlLoad().loadFromReader(bufferedReader) as Map<*, *>?
                } catch (cce: ClassCastException) {
                    throw InvalidConfigurationError(cce)
                }
                // yaml root maps always have string keys in valid defekt configs
                @Suppress("UNCHECKED_CAST")
                YamlConfig(map.orEmpty() as Map<String, Any>, null, null)
            }

        private fun createYamlLoad(): Load =
            Load(
                LoadSettings.builder()
                    .setAllowDuplicateKeys(false)
                    .setAllowRecursiveKeys(false)
                    .setCodePointLimit(YAML_DOC_LIMIT)
                    .setMaxAliasesForCollections(ALIASES_LIMIT)
                    .build()
            )
    }
}

private fun YamlConfig.keySequence(key: String): String = if (parentPath == null) key else "$parentPath > $key"

internal class InvalidConfigurationError(throwable: Throwable) :
    RuntimeException(
        """
            Provided configuration file is invalid: Structure must be of type Map<String, Any>!
            ${throwable.message}
        """.trimIndent(),
        throwable,
    )

private fun Map<*, *>.toPrettyString(recursive: Int): String =
    if (isEmpty()) {
        "{}"
    } else {
        toList()
            .joinToString(separator = ",\n    ", prefix = "{\n    ", postfix = ",\n}") { (key, value) ->
                when {
                    recursive == 0 -> "$key=$value"
                    value is Map<*, *> -> "$key=${value.toPrettyString(recursive - 1).indentLines(4).trim()}"
                    else -> "$key=$value"
                }
            }
    }

internal fun String.indentLines(indent: Int): String {
    val spaces = " ".repeat(indent)
    return lines().joinToString("\n") { spaces + it }
}
