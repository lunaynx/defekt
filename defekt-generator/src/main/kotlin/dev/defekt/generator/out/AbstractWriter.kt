package dev.defekt.generator.out

import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

internal abstract class AbstractWriter(private val outputPrinter: PrintStream) {

    protected abstract val ending: String

    fun write(path: Path, fileName: String, content: () -> String) {
        val filePath = path.resolve("$fileName.$ending")
        val _ = filePath.createParentDirectories()
        filePath.writeText(content())
        outputPrinter.println("Wrote: $filePath")
    }
}

internal class MarkdownEnhancedWriter(outputPrinter: PrintStream) : AbstractWriter(outputPrinter) {

    override val ending: String = "mdx"
}

internal class YamlWriter(outputPrinter: PrintStream) : AbstractWriter(outputPrinter) {

    override val ending: String = "yml"
}

internal class PropertiesWriter(outputPrinter: PrintStream) : AbstractWriter(outputPrinter) {

    override val ending: String = "properties"
}
