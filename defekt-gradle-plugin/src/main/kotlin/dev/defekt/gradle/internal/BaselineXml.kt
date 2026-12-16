package dev.defekt.gradle.internal

import org.xml.sax.Attributes
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedWriter
import java.io.Writer
import java.nio.file.Path
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import javax.xml.stream.XMLOutputFactory
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamWriter
import kotlin.io.path.bufferedWriter
import kotlin.io.path.createParentDirectories
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isRegularFile

internal data class BaselineData(
    val manuallySuppressedIssues: Set<String>,
    val currentIssues: Set<String>,
)

internal object BaselineXml {

    private const val SMELL_BASELINE = "SmellBaseline"
    private const val MANUALLY_SUPPRESSED_ISSUES = "ManuallySuppressedIssues"
    private const val CURRENT_ISSUES = "CurrentIssues"
    private const val ID = "ID"

    fun read(sourcePath: Path): BaselineData {
        try {
            sourcePath.inputStream().use { input ->
                val parser = SAXParserFactory.newInstance()
                    .apply {
                        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                    }
                    .newSAXParser()
                val handler = BaselineSaxHandler()
                parser.parse(input, handler)
                return handler.toBaselineData()
            }
        } catch (error: SAXParseException) {
            val (line, column) = error.lineNumber to error.columnNumber
            throw IllegalStateException("Error on position $line:$column while reading the baseline xml file!", error)
        }
    }

    fun write(targetPath: Path, baseline: BaselineData) {
        try {
            val _ = targetPath.createParentDirectories()
            targetPath.bufferedWriter().addFinalNewLine().use { writer ->
                val xmlWriter = IndentingStreamWriter(XMLOutputFactory.newFactory().createXMLStreamWriter(writer))
                xmlWriter.writeStartDocument()
                xmlWriter.tag(SMELL_BASELINE) {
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
                xmlWriter.writeEndDocument()
            }
        } catch (error: XMLStreamException) {
            val location = error.location
            val line = location?.lineNumber ?: -1
            val column = location?.columnNumber ?: -1
            throw IllegalStateException("Error on position $line:$column while writing the baseline xml file!", error)
        }
    }

    fun update(targetPath: Path, findings: Collection<RecordedFinding>): BaselineData {
        val existing = if (targetPath.exists() && targetPath.isRegularFile()) {
            read(targetPath)
        } else {
            null
        }
        val manuallySuppressed = existing?.manuallySuppressedIssues.orEmpty()
        val currentIds = findings
            .mapTo(linkedSetOf()) { it.baselineId }
            .filterNot { it in manuallySuppressed }
            .sorted()
            .toCollection(linkedSetOf())
        val updated = BaselineData(
            manuallySuppressedIssues = manuallySuppressed.sorted().toCollection(linkedSetOf()),
            currentIssues = currentIds,
        )
        write(targetPath, updated)
        return updated
    }

    private class BaselineSaxHandler : DefaultHandler() {
        private var currentSection: String? = null
        private val content = StringBuilder()
        private val currentIssues = linkedSetOf<String>()
        private val manuallySuppressedIssues = linkedSetOf<String>()

        fun toBaselineData(): BaselineData = BaselineData(manuallySuppressedIssues, currentIssues)

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            when (qName) {
                MANUALLY_SUPPRESSED_ISSUES -> currentSection = MANUALLY_SUPPRESSED_ISSUES
                CURRENT_ISSUES -> currentSection = CURRENT_ISSUES
                ID -> content.setLength(0)
            }
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            if (qName == ID) {
                val idValue = content.toString()
                check(idValue.isNotBlank()) { "The content of the ID element must not be empty" }
                when (currentSection) {
                    MANUALLY_SUPPRESSED_ISSUES -> {
                        val _ = manuallySuppressedIssues.add(idValue)
                    }
                    CURRENT_ISSUES -> {
                        val _ = currentIssues.add(idValue)
                    }
                }
                content.setLength(0)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (currentSection != null) {
                val _ = content.append(ch, start, length)
            }
        }
    }

    private fun Writer.addFinalNewLine(): Writer =
        object : BufferedWriter(this) {
            override fun close() {
                write("\n")
                super.close()
            }
        }

    private inline fun XMLStreamWriter.tag(name: String, init: XMLStreamWriter.() -> Unit) {
        writeStartElement(name)
        init()
        writeEndElement()
    }

    private fun XMLStreamWriter.tag(name: String, content: String) {
        tag(name) {
            writeCharacters(content)
        }
    }
}

private class IndentingStreamWriter(
    private val writer: XMLStreamWriter,
    private val indent: String = "  ",
) : XMLStreamWriter by writer {

    private var currentState: Any = NOTHING
    private val stateStack = ArrayDeque<Any>()
    private var indentationDepth = 0

    private fun onStartTag() {
        stateStack.addFirst(TAG)
        currentState = NOTHING
        writeNewLine()
        writeIndent()
        indentationDepth++
    }

    private fun onEndTag() {
        indentationDepth--
        if (currentState === TAG) {
            writer.writeCharacters("\n")
            writeIndent()
        }
        currentState = stateStack.removeFirst()
    }

    private fun onEmptyTag() {
        currentState = TAG
        writeNewLine()
        writeIndent()
    }

    private fun writeNewLine() {
        if (indentationDepth > 0) {
            writer.writeCharacters("\n")
        }
    }

    private fun writeIndent() {
        if (indentationDepth > 0) {
            repeat(indentationDepth) {
                writer.writeCharacters(indent)
            }
        }
    }

    override fun writeStartDocument() {
        writer.writeStartDocument()
        writer.writeCharacters("\n")
    }

    override fun writeStartDocument(version: String) {
        writer.writeStartDocument(version)
        writer.writeCharacters("\n")
    }

    override fun writeStartDocument(encoding: String, version: String) {
        writer.writeStartDocument(encoding, version)
        writer.writeCharacters("\n")
    }

    override fun writeStartElement(localName: String) {
        onStartTag()
        writer.writeStartElement(localName)
    }

    override fun writeStartElement(namespaceURI: String, localName: String) {
        onStartTag()
        writer.writeStartElement(namespaceURI, localName)
    }

    override fun writeStartElement(prefix: String, localName: String, namespaceURI: String) {
        onStartTag()
        writer.writeStartElement(prefix, localName, namespaceURI)
    }

    override fun writeEmptyElement(namespaceURI: String, localName: String) {
        onEmptyTag()
        writer.writeEmptyElement(namespaceURI, localName)
    }

    override fun writeEmptyElement(prefix: String, localName: String, namespaceURI: String) {
        onEmptyTag()
        writer.writeEmptyElement(prefix, localName, namespaceURI)
    }

    override fun writeEmptyElement(localName: String) {
        onEmptyTag()
        writer.writeEmptyElement(localName)
    }

    override fun writeEndElement() {
        onEndTag()
        writer.writeEndElement()
    }

    override fun writeCharacters(text: String) {
        currentState = DATA
        writer.writeCharacters(text)
    }

    override fun writeCharacters(text: CharArray, start: Int, len: Int) {
        currentState = DATA
        writer.writeCharacters(text, start, len)
    }

    override fun writeCData(data: String) {
        currentState = DATA
        writer.writeCData(data)
    }

    companion object {
        private val NOTHING = Any()
        private val TAG = Any()
        private val DATA = Any()
    }
}
