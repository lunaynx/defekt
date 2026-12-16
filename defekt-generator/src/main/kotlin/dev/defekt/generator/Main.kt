@file:JvmName("Main")

package dev.defekt.generator

/**
 * Entry point for the defekt rule documentation and default configuration generator.
 */
fun main(args: Array<String>) {
    val parsed = GeneratorArgs.parse(args)
    parsed.toGenerator().execute()
}
