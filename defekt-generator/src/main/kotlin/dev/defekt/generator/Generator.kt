package dev.defekt.generator

import dev.defekt.generator.collection.DefektCollector
import java.io.PrintStream
import java.nio.file.Path
import kotlin.time.measureTime

/**
 * Parses rule source files under [inputPaths] and generates default YAML config, deprecation properties,
 * and optional rule documentation.
 */
class Generator(
    private val inputPaths: List<Path>,
    documentationPath: Path?,
    configPath: Path?,
    private val outPrinter: PrintStream,
    configFileName: String = GeneratorArgs.DEFAULT_CONFIG_FILE_NAME,
) {
    private val collector = DefektCollector()
    private val printer = DefektPrinter(documentationPath, configPath, outPrinter, configFileName)

    /**
     * Parses all Kotlin files under [inputPaths], collects rule metadata, and writes configured outputs.
     */
    fun execute() {
        val time = measureTime {
            KotlinFileParser.parsePaths(inputPaths) { ktFiles ->
                ktFiles.forEach(collector::visit)
                printer.print(collector.items)
            }
        }

        outPrinter.println("\nGenerated all defekt documentation in $time.")
    }
}
