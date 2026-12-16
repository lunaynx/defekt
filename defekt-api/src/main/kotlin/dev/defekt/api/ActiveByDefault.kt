package dev.defekt.api

/**
 * Marks a [Rule] or [RuleSetProvider] as active by default.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.SOURCE)
annotation class ActiveByDefault(
    /**
     * The version the rule was activated by default.
     */
    val since: String,
)
