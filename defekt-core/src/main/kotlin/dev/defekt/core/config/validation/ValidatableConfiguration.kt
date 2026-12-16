package dev.defekt.core.config.validation

import dev.defekt.api.Config
import dev.defekt.api.Notification

/**
 * Implemented by [Config] wrappers that know how to validate themselves against a baseline config.
 */
interface ValidatableConfiguration {

    /**
     * Validates this configuration against [baseline], ignoring paths matching [excludePatterns].
     */
    fun validate(baseline: Config, excludePatterns: Set<Regex>): List<Notification>
}
