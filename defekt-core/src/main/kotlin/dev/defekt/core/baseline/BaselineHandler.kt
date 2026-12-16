package dev.defekt.core.baseline

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

internal class BaselineHandler : DefaultHandler() {

    private var currentSection: String? = null
    private val content = StringBuilder()
    private val currentIssues = linkedSetOf<String>()
    private val manuallySuppressedIssues = linkedSetOf<String>()

    fun createBaseline(): DefaultBaseline = DefaultBaseline(manuallySuppressedIssues, currentIssues)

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
                MANUALLY_SUPPRESSED_ISSUES -> manuallySuppressedIssues.add(idValue)
                CURRENT_ISSUES -> currentIssues.add(idValue)
            }
            content.setLength(0)
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (currentSection != null) {
            content.append(ch, start, length)
        }
    }
}
