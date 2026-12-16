package dev.defekt.core.baseline

import dev.defekt.api.Baseline
import org.xml.sax.SAXParseException
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamWriter
import kotlin.io.path.bufferedWriter
import kotlin.io.path.createParentDirectories
import kotlin.io.path.inputStream

/**
 * Reads and writes `<SmellBaseline>` XML baseline files.
 */
class BaselineFormat {

    /**
     * Thrown when a baseline XML file cannot be parsed or serialized.
     */
    class InvalidState(msg: String, error: Throwable) : IllegalStateException(msg, error)

    /**
     * Creates a [DefaultBaseline] from explicit issue ID sets.
     */
    fun of(manuallySuppressedIssues: Set<String>, currentIssues: Set<String>): DefaultBaseline =
        DefaultBaseline(manuallySuppressedIssues, currentIssues)

    /**
     * Parses a `<SmellBaseline>` XML file at [sourcePath].
     */
    fun read(sourcePath: Path): DefaultBaseline {
        try {
            sourcePath.inputStream().use { input ->
                val parser = SAXParserFactory.newInstance()
                    .apply {
                        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                    }
                    .newSAXParser()
                val handler = BaselineHandler()
                parser.parse(input, handler)
                return handler.createBaseline()
            }
        } catch (error: SAXParseException) {
            val (line, column) = error.lineNumber to error.columnNumber
            throw InvalidState("Error on position $line:$column while reading the baseline xml file!", error)
        }
    }

    /**
     * Writes [baseline] to [targetPath] as pretty-printed `<SmellBaseline>` XML.
     */
    fun write(targetPath: Path, baseline: Baseline) {
        try {
            targetPath.createParentDirectories()
            targetPath.bufferedWriter().addFinalNewLine().use { writer ->
                writer.streamXml().prettyPrinter().save(baseline)
            }
        } catch (error: XMLStreamException) {
            val location = error.location
            val line = location?.lineNumber ?: -1
            val column = location?.columnNumber ?: -1
            throw InvalidState("Error on position $line:$column while writing the baseline xml file!", error)
        }
    }

    private fun XMLStreamWriter.save(baseline: Baseline) {
        document {
            tag(SMELL_BASELINE) {
                if (baseline.manuallySuppressedIssues.isEmpty()) {
                    writeEmptyElement(MANUALLY_SUPPRESSED_ISSUES)
                } else {
                    tag(MANUALLY_SUPPRESSED_ISSUES) {
                        baseline.manuallySuppressedIssues.forEach { tag(ID, it) }
                    }
                }

                if (baseline.currentIssues.isEmpty()) {
                    writeEmptyElement(CURRENT_ISSUES)
                } else {
                    tag(CURRENT_ISSUES) {
                        baseline.currentIssues.forEach { tag(ID, it) }
                    }
                }
            }
        }
    }
}
