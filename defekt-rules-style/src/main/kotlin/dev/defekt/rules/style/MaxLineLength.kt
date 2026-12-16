package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.lastArgumentMatchesKotlinReferenceUrlSyntax
import dev.defekt.fir.utils.lastArgumentMatchesMarkdownUrlSyntax
import dev.defekt.fir.utils.lastArgumentMatchesUrl
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule reports lines of code which exceed a defined maximum line length.
 *
 * Long lines might be hard to read on smaller screens or printouts. Additionally, having a maximum line length
 * in the codebase will help make the code more uniform.
 */
@ActiveByDefault(since = "1.0.0")
class MaxLineLength(config: Config) :
    Rule(config, "Line detected, which is longer than the defined maximum line length in the code style.") {

    @Configuration("maximum line length")
    private val maxLineLength: Int by config(DEFAULT_IDEA_LINE_LENGTH)

    @Configuration("if package statements should be ignored")
    private val excludePackageStatements: Boolean by config(true)

    @Configuration("if import statements should be ignored")
    private val excludeImportStatements: Boolean by config(true)

    @Configuration("if comment statements should be ignored")
    private val excludeCommentStatements: Boolean by config(false)

    @Configuration("if raw strings should be ignored")
    private val excludeRawStrings: Boolean by config(true)

    override fun visitFile(file: FirFile) {
        val text = fileContext.text
        val rawStringRanges = if (excludeRawStrings) {
            lightTree?.let(::collectRawStringRanges).orEmpty()
        } else {
            emptyList()
        }

        var offset = 0
        val length = text.length
        while (offset <= length) {
            var lineEnd = offset
            while (lineEnd < length && text[lineEnd] != '\n' && text[lineEnd] != '\r') {
                lineEnd++
            }
            val line = text.substring(offset, lineEnd)
            if (!isValidLine(line, offset, rawStringRanges)) {
                val location = fileContext.locationOf(offset, lineEnd)
                val trimmed = line.trim()
                val signature = trimmed.ifEmpty { fileContext.signatureOf(file) }
                val entity = Entity(
                    signature = signature,
                    location = location,
                    source = file.source,
                    element = null,
                )
                report(Finding(entity, description))
            }
            if (lineEnd >= length) break
            offset = if (text[lineEnd] == '\r' && lineEnd + 1 < length && text[lineEnd + 1] == '\n') {
                lineEnd + 2
            } else {
                lineEnd + 1
            }
        }
    }

    private fun isValidLine(line: String, lineStartOffset: Int, rawStringRanges: List<IntRange>): Boolean =
        line.length <= maxLineLength ||
            isIgnoredStatement(line, lineStartOffset, rawStringRanges) ||
            line.lastArgumentMatchesUrl() ||
            line.lastArgumentMatchesMarkdownUrlSyntax() ||
            line.lastArgumentMatchesKotlinReferenceUrlSyntax()

    private fun isIgnoredStatement(
        line: String,
        lineStartOffset: Int,
        rawStringRanges: List<IntRange>,
    ): Boolean =
        containsIgnoredPackageStatement(line) ||
            containsIgnoredImportStatement(line) ||
            containsIgnoredCommentStatement(line) ||
            containsIgnoredRawString(line, lineStartOffset, rawStringRanges)

    private fun containsIgnoredRawString(
        line: String,
        lineStartOffset: Int,
        rawStringRanges: List<IntRange>,
    ): Boolean {
        if (!excludeRawStrings || rawStringRanges.isEmpty()) return false
        val firstNonWhitespace = line.indexOfFirst { !it.isWhitespace() }
        if (firstNonWhitespace < 0) return false
        val lastNonWhitespace = line.indexOfLast { !it.isWhitespace() }
        val trimmedStart = lineStartOffset + firstNonWhitespace
        val trimmedEnd = lineStartOffset + lastNonWhitespace + 1
        return rawStringRanges.any { range ->
            trimmedStart >= range.first && trimmedEnd <= range.last
        }
    }

    private fun collectRawStringRanges(tree: LightTreeContext): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                val start = tree.startOffset(node)
                val end = tree.endOffset(node)
                if (end - start >= RAW_STRING_DELIMITER.length &&
                    tree.sourceText.startsWith(RAW_STRING_DELIMITER, startIndex = start)
                ) {
                    val _ = ranges.add(start..end)
                }
            }
        }
        return ranges
    }

    private fun containsIgnoredPackageStatement(line: String): Boolean =
        excludePackageStatements && line.trimStart().startsWith("package ")

    private fun containsIgnoredImportStatement(line: String): Boolean =
        excludeImportStatements && line.trimStart().startsWith("import ")

    private fun containsIgnoredCommentStatement(line: String): Boolean {
        if (!excludeCommentStatements) return false
        val trimmed = line.trimStart()
        return trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")
    }

    companion object {
        private const val DEFAULT_IDEA_LINE_LENGTH = 120
        private const val RAW_STRING_DELIMITER = "\"\"\""
    }
}
