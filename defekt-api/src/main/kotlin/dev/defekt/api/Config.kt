package dev.defekt.api

import kotlin.reflect.KClass

/**
 * Holds configuration values for rule sets and individual rules.
 */
interface Config {

    /**
     * The parent [Config] of this configuration, or `null` if this is the root configuration.
     */
    val parent: Config?

    /**
     * Returns the nested configuration under [key].
     */
    fun subConfig(key: String): Config

    /**
     * Returns the set of all immediate sub-configuration keys.
     */
    fun subConfigKeys(): Set<String>

    /**
     * Returns the value stored under [key] cast to [type], or `null` if absent.
     */
    fun <T : Any> valueOrNull(key: String, type: KClass<T>): T?

    companion object {

        /**
         * An empty configuration with no properties, typically used in tests or defaults.
         */
        val empty: Config = object : Config {
            override val parent: Config = this

            override fun subConfig(key: String): Config = this

            override fun subConfigKeys(): Set<String> = emptySet()

            override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? = null

            override fun toString(): String = "Config.empty"
        }

        const val ACTIVE_KEY: String = "active"
        const val ALIASES_KEY: String = "aliases"
        const val IGNORE_ANNOTATED_KEY: String = "ignoreAnnotated"
        const val IGNORE_FUNCTION_KEY: String = "ignoreFunction"
        const val SEVERITY_KEY: String = "severity"
        const val EXCLUDES_KEY: String = "excludes"
        const val INCLUDES_KEY: String = "includes"
    }
}

/**
 * Returns the value stored under [key], or [default] when absent.
 */
inline fun <reified T : Any> Config.valueOrDefault(key: String, default: T): T = valueOrNull(key, T::class) ?: default

/**
 * Returns the value stored under [key], or `null` when absent.
 */
inline fun <reified T : Any> Config.valueOrNull(key: String): T? = valueOrNull(key, T::class)
