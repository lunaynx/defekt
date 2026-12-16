package dev.defekt.core.config

/**
 * Thrown when configuration validation detects one or more invalid configuration entries.
 */
class InvalidConfig(message: String) : RuntimeException(message)
