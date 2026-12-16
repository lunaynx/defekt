package dev.defekt.generator.printer.defaultconfig

import dev.defekt.generator.collection.Rule

/**
 * Holds a list of default `ignoreAnnotated` values for rules.
 */
val ignoreAnnotatedDefaults: Array<IgnoreAnnotated> = arrayOf(TestIgnoreAnnotated)

/**
 * Tracks rules that need an extra `ignoreAnnotated` property when printing the default defekt YAML config.
 */
abstract class IgnoreAnnotated {
    abstract val annotations: List<String>
    abstract val rules: Set<String>

    /**
     * Returns the default ignored annotation names for [rule], or `null` if none apply.
     */
    fun getAnnotations(rule: Rule): List<String>? = if (rule.name in rules) annotations else null
}

private object TestIgnoreAnnotated : IgnoreAnnotated() {
    override val annotations = listOf("Test")
    override val rules = setOf("ImplicitUnitReturnType")
}
