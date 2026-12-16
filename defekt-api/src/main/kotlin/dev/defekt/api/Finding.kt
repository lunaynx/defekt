package dev.defekt.api

/**
 * Represents a problem detected by a [Rule] in Kotlin source code.
 */
class Finding(
    val entity: Entity,
    val message: String,
    val references: List<Entity> = emptyList(),
    val suppressReasons: List<String> = emptyList(),
) {
    init {
        require(message.isNotBlank()) { "The message should not be empty" }
    }

    override fun toString(): String =
        "Finding(entity=$entity, message=$message, references=$references, suppressReasons=$suppressReasons)"
}
