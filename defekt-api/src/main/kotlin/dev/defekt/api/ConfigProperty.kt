package dev.defekt.api

import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty
import kotlin.reflect.KProperty0

/**
 * Creates a delegated read-only property for [Rule] configuration lookup using the property name as key.
 *
 * The value is read and memoized on first access. Only [String], [Int], [Boolean], [List] of [String],
 * and [ValuesWithReason] are supported as [defaultValue].
 */
fun <T : Any> config(defaultValue: T): ReadOnlyProperty<Rule, T> = config(defaultValue) { it }

/**
 * Creates a delegated read-only property for [Rule] configuration lookup with a one-time [transformer].
 *
 * Only [String], [Int], [Boolean], [List] of [String], and [ValuesWithReason] are supported as [defaultValue].
 */
fun <T : Any, U : Any> config(defaultValue: T, transformer: (T) -> U): ReadOnlyProperty<Rule, U> =
    TransformedConfigProperty(defaultValue, transformer)

/**
 * Creates a delegated read-only property that falls back to [fallbackProperty] when the primary key is absent.
 *
 * Intended for configuration migration scenarios.
 */
fun <T : Any> configWithFallback(fallbackProperty: KProperty0<T>, defaultValue: T): ReadOnlyProperty<Rule, T> =
    configWithFallback(fallbackProperty, defaultValue) { it }

/**
 * Creates a delegated read-only property with [transformer] that falls back to [fallbackProperty] when absent.
 *
 * Intended for configuration migration scenarios.
 */
fun <T : Any, U : Any> configWithFallback(
    fallbackProperty: KProperty0<U>,
    defaultValue: T,
    transformer: (T) -> U,
): ReadOnlyProperty<Rule, U> = FallbackConfigProperty(fallbackProperty, defaultValue, transformer)

private fun <T : Any> getValueOrDefault(config: Config, propertyName: String, defaultValue: T): T {
    // cast is safe because each branch matches the runtime type of defaultValue
    @Suppress("UNCHECKED_CAST")
    return when (defaultValue) {
        is ValuesWithReason -> config.getValuesWithReasonOrDefault(propertyName, defaultValue) as T
        is List<*> -> config.getListOrDefault(propertyName, defaultValue) as T
        is String -> config.valueOrDefault<String>(propertyName, defaultValue) as T
        is Boolean -> config.valueOrDefault<Boolean>(propertyName, defaultValue) as T
        is Int -> config.valueOrDefault<Int>(propertyName, defaultValue) as T
        else -> error(
            "${defaultValue.javaClass} is not supported for delegated config property '$propertyName'. " +
                "Use one of String, Boolean, Int, List<String>, or ValuesWithReason instead."
        )
    }
}

private fun Config.getListOrDefault(propertyName: String, defaultValue: List<*>): List<String> {
    val value = valueOrDefault(propertyName, defaultValue)
    return if (value.all { it is String }) {
        // every element was verified to be a String directly above
        @Suppress("UNCHECKED_CAST")
        value as List<String>
    } else {
        error("Only lists of strings are supported. '$propertyName' is invalid.")
    }
}

private fun Config.getValuesWithReasonOrDefault(
    propertyName: String,
    defaultValue: ValuesWithReason,
): ValuesWithReason {
    val valuesAsList: List<*> = valueOrNull(propertyName) ?: return defaultValue
    return ValuesWithReason(
        valuesAsList.map { item ->
            when (item) {
                is String -> ValueWithReason(item)
                is Map<*, *> -> {
                    val value = item["value"] as? String
                        ?: throw InvalidConfigurationError(
                            IllegalArgumentException("Missing or non-string 'value' in '$propertyName'.")
                        )
                    val rawReason = item["reason"]
                    if (rawReason != null && rawReason !is String) {
                        throw InvalidConfigurationError(
                            IllegalArgumentException("Non-string 'reason' in '$propertyName'.")
                        )
                    }
                    ValueWithReason(value = value, reason = rawReason)
                }
                else -> error(
                    "Only lists of strings and/or maps with keys 'value' and 'reason' are supported. " +
                        "'$propertyName' is invalid."
                )
            }
        }
    )
}

internal class InvalidConfigurationError(throwable: Throwable) :
    RuntimeException(
        """
            Provided configuration file is invalid: Structure must be of type Map<String,Any>!
            ${throwable.message}
        """.trimIndent(),
        throwable,
    )

private abstract class MemoizedConfigProperty<U : Any> : ReadOnlyProperty<Rule, U> {
    private var value: U? = null

    override fun getValue(thisRef: Rule, property: KProperty<*>): U =
        value ?: doGetValue(thisRef, property).also { value = it }

    abstract fun doGetValue(thisRef: Rule, property: KProperty<*>): U
}

private class TransformedConfigProperty<T : Any, U : Any>(
    private val defaultValue: T,
    private val transform: (T) -> U,
) : MemoizedConfigProperty<U>() {
    override fun doGetValue(thisRef: Rule, property: KProperty<*>): U =
        transform(getValueOrDefault(thisRef.config, property.name, defaultValue))
}

private class FallbackConfigProperty<T : Any, U : Any>(
    private val fallbackProperty: KProperty0<U>,
    private val defaultValue: T,
    private val transform: (T) -> U,
) : MemoizedConfigProperty<U>() {
    override fun doGetValue(thisRef: Rule, property: KProperty<*>): U {
        if (thisRef.config.isConfigured(property.name)) {
            return transform(getValueOrDefault(thisRef.config, property.name, defaultValue))
        }
        if (thisRef.config.isConfigured(fallbackProperty.name)) {
            return fallbackProperty.get()
        }
        return transform(defaultValue)
    }

    private fun Config.isConfigured(propertyName: String): Boolean = valueOrNull<Any>(propertyName) != null
}
