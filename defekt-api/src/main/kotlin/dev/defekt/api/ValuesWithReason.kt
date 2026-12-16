package dev.defekt.api

import dev.drewhamilton.poko.Poko

/**
 * Creates a [ValuesWithReason] collection from value/reason pairs for use with the [config] delegate.
 */
fun valuesWithReason(vararg values: Pair<String, String?>): ValuesWithReason =
    valuesWithReason(values.map { ValueWithReason(it.first, it.second) })

/**
 * Creates a [ValuesWithReason] collection from [values] for use with the [config] delegate.
 */
fun valuesWithReason(values: List<ValueWithReason>): ValuesWithReason = ValuesWithReason(values)

/**
 * Typed wrapper around a list of [ValueWithReason] entries to avoid JVM type erasure in [config] delegates.
 */
@Poko
class ValuesWithReason internal constructor(private val values: List<ValueWithReason>) :
    Iterable<ValueWithReason> by values

/**
 * A configured string value paired with an optional explanation.
 *
 * @property value the configured value.
 * @property reason an optional explanation for why the value is configured.
 */
@Poko
class ValueWithReason(val value: String, val reason: String? = null)
