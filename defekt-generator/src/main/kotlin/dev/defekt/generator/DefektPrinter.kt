package dev.defekt.generator

import dev.defekt.generator.collection.RuleSetPage
import dev.defekt.generator.out.MarkdownEnhancedWriter
import dev.defekt.generator.out.PropertiesWriter
import dev.defekt.generator.out.YamlWriter
import dev.defekt.generator.printer.DeprecatedPrinter
import dev.defekt.generator.printer.RuleSetPagePrinter
import dev.defekt.generator.printer.defaultconfig.ConfigPrinter
import java.io.PrintStream
import java.nio.file.Path

/**
 * Writes generated rule documentation, default YAML configuration, and deprecation metadata to disk.
 */
class DefektPrinter(
    private val documentationPath: Path?,
    private val configPath: Path?,
    outPrinter: PrintStream,
    private val configFileName: String = GeneratorArgs.DEFAULT_CONFIG_FILE_NAME,
) {

    private val markdownEnhancedWriter = MarkdownEnhancedWriter(outPrinter)
    private val yamlWriter = YamlWriter(outPrinter)
    private val propertiesWriter = PropertiesWriter(outPrinter)

    /**
     * Renders and writes all outputs for the collected [pages].
     */
    fun print(pages: List<RuleSetPage>) {
        if (documentationPath != null) {
            pages.forEach {
                markdownEnhancedWriter.write(documentationPath, it.ruleSet.name) {
                    markdownHeader(it.ruleSet.name) + "\n" + RuleSetPagePrinter.print(it)
                }
            }
        }
        if (configPath != null) {
            yamlWriter.write(configPath, configFileName) { ConfigPrinter.print(pages) }
            propertiesWriter.write(configPath, "deprecation") { DeprecatedPrinter.print(pages) }
        }
    }

    private fun markdownHeader(ruleSetName: String): String =
        """
            ---
            title: ${ruleSetName[0].uppercaseChar()}${ruleSetName.substring(1)} Rule Set
            sidebar: home_sidebar
            keywords: [rules, $ruleSetName]
            permalink: $ruleSetName.html
            toc: true
            folder: documentation
            ---
        """.trimIndent()
}
