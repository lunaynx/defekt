package dev.defekt.generator.printer

/**
 * Formats collected rule metadata of type [T] into a documentation or configuration string.
 */
interface DocumentationPrinter<in T> {

    /**
     * Renders [item] to its string representation.
     */
    fun print(item: T): String
}
