package dev.defekt.api

import dev.drewhamilton.poko.Poko

/**
 * Represents a diagnostic notification produced during configuration validation or analysis setup.
 */
@Poko
class Notification(val message: String, val level: Level) {

    /**
     * Severity level of a [Notification].
     */
    enum class Level {
        Info,
        Warning,
        Error,
    }

    override fun toString(): String = "$level: $message"
}
