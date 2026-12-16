package dev.defekt.api

/**
 * Provides aliases for the annotated rule, commonly used for suppression under alternate names.
 *
 * @property values the aliases of the annotated rule.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class Alias(vararg val values: String)
