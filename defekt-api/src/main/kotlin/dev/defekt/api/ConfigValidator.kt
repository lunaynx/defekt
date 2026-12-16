package dev.defekt.api

/**
 * Extension point for validating parts of a [Config] before analysis runs.
 */
interface ConfigValidator {

    /**
     * Unique identifier for this validator.
     */
    val id: String

    /**
     * Validates [config] and returns any warning or error [Notification]s.
     */
    fun validate(config: Config): Collection<Notification>
}
