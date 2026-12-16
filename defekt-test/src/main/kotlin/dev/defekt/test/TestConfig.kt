package dev.defekt.test

import dev.defekt.api.Config
import dev.defekt.api.ValueWithReason
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * In-memory [Config] implementation backed by a map for rule unit tests.
 */
class TestConfig private constructor(
    override val parent: Config?,
    private val values: Map<String, Any>,
) : Config {

    /**
     * Creates a [TestConfig] with an explicit [parent] and key-value [pairs].
     */
    constructor(parent: Config?, vararg pairs: Pair<String, Any>) : this(parent, pairs.toMap())

    /**
     * Creates a root [TestConfig] backed by [pairs].
     */
    constructor(vararg pairs: Pair<String, Any>) : this(Config.empty, *pairs)

    override fun subConfig(key: String): TestConfig {
        // nested maps in test configs always use String keys
        @Suppress("UNCHECKED_CAST")
        val value = values.getOrDefault(key, emptyMap<String, Any>()) as Map<String, Any>
        return TestConfig(this, value)
    }

    override fun subConfigKeys(): Set<String> = values.keys

    override fun <T : Any> valueOrNull(key: String, type: KClass<T>): T? =
        type.cast(values[key] ?: return null)
}

/**
 * Converts a [ValueWithReason] into its YAML/map configuration representation.
 */
fun ValueWithReason.toConfig(): Map<String, String?> = mapOf("value" to value, "reason" to reason)
