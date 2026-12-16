package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Location
import dev.defekt.api.Rule
import dev.defekt.api.SourceLocation
import dev.defekt.api.TextLocation
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule ensures that raw strings have a consistent indentation.
 *
 * The content of a multi line raw string should have the same indentation as the enclosing expression plus the
 * configured indentSize. The closing triple-quotes (`"""`)  must have the same indentation as the enclosing expression.
 *
 * Warning: Rule `MultilineRawStringIndentation` overlaps with `StringTemplateIndent` from the ktlint rule set.
 *
 * <noncompliant>
 * val a = """
 * Hello World!
 * How are you?
 * """.trimMargin()
 *
 * val a = """
 *         Hello World!
 *         How are you?
 *         """.trimMargin()
 * </noncompliant>
 *
 * <compliant>
 * val a = """
 *     Hello World!
 *     How are you?
 * """.trimMargin()
 *
 * val a = """
 *     Hello World!
 *       How are you?
 * """.trimMargin()
 * </compliant>
 */
class MultilineRawStringIndentation(config: Config) :
    Rule(config, "The indentation of the raw String should be consistent") {

    @Configuration("indentation size")
    private val indentSize by config(4)

    @Configuration("allows to provide a list of multiline string trimming methods")
    private val trimmingMethods: List<String> by config(listOf("trimIndent", "trimMargin"))

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        val lines = fileContext.text.lines()
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                checkStringTemplate(node, tree, lines)
            }
        }
    }

    private fun checkStringTemplate(node: LighterASTNode, tree: LightTreeContext, lines: List<String>) {
        if (!tree.isRawStringWithLineBreak(node) || !tree.isTrimmed(node, trimmingMethods)) return

        if (!tree.isSurroundedByLineBreaks(node)) {
            report(
                node,
                "A multiline raw string should start with a break line and should end with another",
            )
            return
        }

        val firstLineNumber = tree.lineAndColumn(tree.startOffset(node)).line
        val baseIndent = lines.getOrNull(firstLineNumber - 1)?.countIndent() ?: return
        val lineCount = tree.textOf(node).lines().count()
        val lastLineNumber = firstLineNumber + lineCount - 1

        checkContent(node, desiredIndent = baseIndent + indentSize, (firstLineNumber + 1)..(lastLineNumber - 1), lines)
        checkClosing(node, desiredIndent = baseIndent, lastLineNumber, lines)
    }

    private fun checkContent(
        node: LighterASTNode,
        desiredIndent: Int,
        lineNumberRange: IntRange,
        fileLines: List<String>,
    ) {
        data class LineInformation(val lineNumber: Int, val line: String, val currentIndent: Int)

        val indentation = lineNumberRange.map { lineNumber ->
            val line = fileLines[lineNumber - 1]
            LineInformation(lineNumber, line, line.countIndent())
        }

        if (indentation.isEmpty()) return

        val underIndentedLines = indentation.filter { (_, line, currentIndent) ->
            line.isNotEmpty() && currentIndent < desiredIndent
        }

        if (underIndentedLines.isNotEmpty()) {
            underIndentedLines.forEach { (lineNumber, line, currentIndent) ->
                val location = locationFor(
                    fileLines,
                    SourceLocation(lineNumber, if (line.isBlank()) 1 else currentIndent + 1),
                    SourceLocation(lineNumber, line.length + 1),
                )
                reportAt(node, location, message(desiredIndent, currentIndent))
            }
        } else {
            // empty lines are allowed, so only the indentation of non-empty lines matters
            val nonEmptyLines = indentation.filter { (_, line, _) -> line.isNotEmpty() }
            if (nonEmptyLines.isNotEmpty() &&
                nonEmptyLines.none { (_, _, currentIndent) -> currentIndent == desiredIndent }
            ) {
                val location = locationFor(
                    fileLines,
                    SourceLocation(nonEmptyLines.first().lineNumber, desiredIndent + 1),
                    SourceLocation(nonEmptyLines.last().lineNumber, nonEmptyLines.last().line.length + 1),
                )
                reportAt(
                    node,
                    location,
                    message(desiredIndent, nonEmptyLines.minOf { (_, _, indent) -> indent }),
                )
            }
        }
    }

    private fun checkClosing(
        node: LighterASTNode,
        desiredIndent: Int,
        lineNumber: Int,
        fileLines: List<String>,
    ) {
        val currentIndent = fileLines[lineNumber - 1].countIndent()
        if (currentIndent != desiredIndent) {
            val location = if (currentIndent < desiredIndent) {
                locationFor(
                    fileLines,
                    SourceLocation(lineNumber, currentIndent + 1),
                    SourceLocation(lineNumber, currentIndent + "\"\"\"".length + 1),
                )
            } else {
                locationFor(
                    fileLines,
                    SourceLocation(lineNumber, desiredIndent + 1),
                    SourceLocation(lineNumber, currentIndent + 1),
                )
            }
            reportAt(node, location, message(desiredIndent, currentIndent))
        }
    }

    private fun reportAt(node: LighterASTNode, location: Location, message: String) {
        val entity = Entity(
            signature = fileContext.signatureOf(node),
            location = location,
            source = fileContext.sourceElementOf(node),
        )
        report(Finding(entity, message))
    }

    private fun locationFor(fileLines: List<String>, start: SourceLocation, end: SourceLocation): Location {
        var startOffset = 0
        for (i in 1..<start.line) {
            startOffset += fileLines[i - 1].length + 1
        }
        var endOffset = startOffset
        for (i in start.line..<end.line) {
            endOffset += fileLines[i - 1].length + 1
        }
        return Location(
            source = start,
            endSource = end,
            text = TextLocation(startOffset + start.column - 1, endOffset + end.column - 1),
            path = fileContext.path,
        )
    }
}

private val STRING_TEMPLATE_ENTRY_TYPES = setOf(
    KtNodeTypes.LITERAL_STRING_TEMPLATE_ENTRY,
    KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY,
    KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY,
    KtNodeTypes.ESCAPE_STRING_TEMPLATE_ENTRY,
)

private fun message(desiredIndent: Int, currentIndent: Int): String =
    "The indentation should be $desiredIndent but it is $currentIndent."

private fun LightTreeContext.isSurroundedByLineBreaks(node: LighterASTNode): Boolean {
    val entries = children(node).filter { it.tokenType in STRING_TEMPLATE_ENTRY_TYPES }
    return entries.takeWhile { isBlankOrLineBreak(it) }.any { textOf(it) == "\n" } &&
        entries.takeLastWhile { isBlankOrLineBreak(it) }.any { textOf(it) == "\n" }
}

private fun LightTreeContext.isBlankOrLineBreak(entry: LighterASTNode): Boolean {
    if (entry.tokenType != KtNodeTypes.LITERAL_STRING_TEMPLATE_ENTRY) return false
    val text = textOf(entry)
    return text.all { it.isTabChar() } || text == "\n"
}

private fun Char.isTabChar(): Boolean = this == ' ' || this == '\t'

private fun String.countIndent(): Int = takeWhile { it.isTabChar() }.count()
