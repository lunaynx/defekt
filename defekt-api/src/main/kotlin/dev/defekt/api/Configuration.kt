package dev.defekt.api

/**
 * Annotates a property to specify a configuration option for a [Rule] or [RuleSetProvider].
 *
 * @property description a human-readable description of the configuration option.
 */
@Target(AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.RUNTIME)
annotation class Configuration(val description: String)
