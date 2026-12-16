package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule reports lines that end with a whitespace.
 *
 * Note: in KDoc comments we use Markdown, so two spaces at the end of lines should be allowed.
 * However, JetBrains haven't implemented this in their flavour of "standard" Markdown yet
 * ([in Dokka](https://github.com/Kotlin/dokka/issues/2823),
 * nor [in KTIJ](https://youtrack.jetbrains.com/issue/KTIJ-6702/KDoc-Dokka-allow-for-newlines-line-breaks-inside-paragraphs)),
 * which means Markdown line-breaks in KDoc are really only trailing whitespace for now.
 */
class TrailingWhitespace(config: Config) :
    Rule(config, "Whitespaces at the end of a line are unnecessary and can be removed.") {

    override fun visit(root: FirFile) {
        val text = fileContext.text
        val stringRanges = lightTree?.let(::collectStringRanges).orEmpty()

        var lineStart = 0
        var lineIndex = 0
        while (lineStart <= text.length) {
            val lineEnd = findLineEnd(text, lineStart)
            val trailingWhitespaces = countTrailingWhitespace(text, lineStart, lineEnd)
            if (trailingWhitespaces > 0) {
                val startOffset = lineEnd - trailingWhitespaces
                if (!isInsideString(startOffset, lineEnd, stringRanges)) {
                    val location = fileContext.locationOf(startOffset, lineEnd)
                    val entity = Entity(
                        signature = fileContext.signatureOf(root),
                        location = location,
                        source = root.source,
                        element = root,
                    )
                    report(Finding(entity, "Line ${lineIndex + 1} ends with a whitespace."))
                }
            }

            if (lineEnd >= text.length) break
            lineStart = if (text[lineEnd] == '\r' && lineEnd + 1 < text.length && text[lineEnd + 1] == '\n') {
                lineEnd + 2
            } else {
                lineEnd + 1
            }
            lineIndex++
        }
    }

    private fun collectStringRanges(tree: LightTreeContext): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        tree.walk(tree.root) { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                val _ = ranges.add(tree.startOffset(node)..<tree.endOffset(node))
            }
        }
        return ranges
    }

    private fun isInsideString(startOffset: Int, endOffset: Int, stringRanges: List<IntRange>): Boolean =
        stringRanges.any { range -> startOffset >= range.first && endOffset <= range.last + 1 && startOffset <= range.last }

    private fun findLineEnd(text: CharSequence, start: Int): Int {
        var index = start
        while (index < text.length && text[index] != '\n' && text[index] != '\r') {
            index++
        }
        return index
    }

    private fun countTrailingWhitespace(text: CharSequence, start: Int, end: Int): Int {
        var index = end - 1
        while (index >= start && (text[index] == ' ' || text[index] == '\t')) {
            index--
        }
        return end - index - 1
    }
}
