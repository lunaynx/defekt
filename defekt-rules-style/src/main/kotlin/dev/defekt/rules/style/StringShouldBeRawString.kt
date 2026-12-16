package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports when the string can be converted to Kotlin raw string.
 * Usage of a raw string is preferred as that avoids the need for escaping strings escape characters like \n, \t, ".
 * Raw string also allows us to represent multiline string without the need of \n.
 * Also, see [Kotlin coding convention](https://kotlinlang.org/docs/coding-conventions.html#strings)  for
 * recommendation on using multiline strings.
 *
 * <noncompliant>
 * val windowJson = "{\n" +
 *                  "  \"window\": {\n" +
 *                  "    \"title\": \"Sample Quantum With AI and ML Widget\",\n" +
 *                  "    \"name\": \"main_window\",\n" +
 *                  "    \"width\": 500,\n" +
 *                  "    \"height\": 500\n" +
 *                  "  }\n" +
 *                  "}"
 *
 * val patRegex = "/^(\\/[^\\/]+){0,2}\\/?\$/gm\n"
 * </noncompliant>
 *
 * <compliant>
 * val windowJson = """
 *     {
 *         "window": {
 *             "title": "Sample Quantum With AI and ML Widget",
 *             "name": "main_window",
 *             "width": 500,
 *             "height": 500
 *         }
 *     }
 * """.trimIndent()
 *
 * val patRegex = """/^(\/[^\/]+){0,2}\/?$/gm"""
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class StringShouldBeRawString(config: Config) : Rule(config, "The string can be converted to raw string.") {

    @Configuration("maximum escape characters allowed")
    private val maxEscapedCharacterCount by config(2)

    @Configuration("list of characters to ignore")
    private val ignoredCharacters by config(emptyList<String>())

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                checkStringTemplate(tree, node)
            }
        }
    }

    private fun checkStringTemplate(tree: LightTreeContext, expression: LighterASTNode) {
        val callExpression = findParentOfType(tree, expression, KtNodeTypes.CALL_EXPRESSION)
        if (callExpression != null && calleeText(tree, callExpression) in listOfAllowedMethod) {
            return
        }

        if (tree.textOf(expression).matches(regexForOnlyQuotes)) {
            return
        }

        val expressionParent = firstNonParenthesizedParent(tree, expression)
        val rootElement = getRootExpression(tree, expression)
        if (
            expressionParent?.tokenType != KtNodeTypes.BINARY_EXPRESSION ||
            (rootElement != null && isPivotElementInTheTree(tree, expression, rootElement))
        ) {
            val stringsToProcess = rootElement?.let { getStringSequenceExcludingRawString(tree, it).toList() }.orEmpty()
            if (stringsToProcess.any { containsNonRawStringEscape(tree, it) }) {
                return
            }
            val hasNoViolations = stringsToProcess.asSequence().flatMap { stringNode ->
                REGEX_FOR_ESCAPE_CHARS.findAll(tree.textOf(stringNode)).filter {
                    it.value !in ignoredCharacters
                }
            }.drop(maxEscapedCharacterCount).none()
            if (!hasNoViolations) {
                report(
                    Finding(
                        Entity.from(rootElement ?: expression, fileContext),
                        "String with escape characters should be converted to raw string",
                    )
                )
            }
        }
    }

    private fun containsNonRawStringEscape(tree: LightTreeContext, stringNode: LighterASTNode): Boolean =
        tree.childrenOfType(stringNode, KtNodeTypes.ESCAPE_STRING_TEMPLATE_ENTRY).any {
            tree.textOf(it) !in RAW_STRING_EXPRESSIBLE_ESCAPES
        }

    private fun isSingleQuoted(tree: LightTreeContext, stringNode: LighterASTNode): Boolean =
        tree.firstChildOfType(stringNode, KtTokens.OPEN_QUOTE)?.let(tree::textOf) == "\""

    private fun isPivotElementInTheTree(
        tree: LightTreeContext,
        expression: LighterASTNode,
        rootElement: LighterASTNode,
    ): Boolean {
        val leftMost = leftMostElementOfLeftSubtree(tree, rootElement)
        val pivot = if (leftMost.tokenType == KtNodeTypes.STRING_TEMPLATE) {
            leftMost
        } else {
            rightMostElementOfRightSubtree(tree, rootElement)
        }
        return expression == pivot
    }

    private fun leftMostElementOfLeftSubtree(tree: LightTreeContext, node: LighterASTNode): LighterASTNode {
        val leftChild = binaryOperands(tree, node)?.first?.let { deparenthesize(tree, it) } ?: return node
        return leftMostElementOfLeftSubtree(tree, leftChild)
    }

    private fun rightMostElementOfRightSubtree(tree: LightTreeContext, node: LighterASTNode): LighterASTNode {
        val rightChild = binaryOperands(tree, node)?.second?.let { deparenthesize(tree, it) } ?: return node
        return rightMostElementOfRightSubtree(tree, rightChild)
    }

    private fun getStringSequenceExcludingRawString(
        tree: LightTreeContext,
        root: LighterASTNode,
    ): Sequence<LighterASTNode> {
        fun collect(node: LighterASTNode): Sequence<LighterASTNode> = sequence {
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                yield(node)
            } else if (node.tokenType == KtNodeTypes.BINARY_EXPRESSION) {
                val operands = binaryOperands(tree, node)
                if (operands != null) {
                    yieldAll(collect(deparenthesize(tree, operands.first)))
                    yieldAll(collect(deparenthesize(tree, operands.second)))
                }
            }
        }
        return collect(root).filter { isSingleQuoted(tree, it) }
    }

    private fun getRootExpression(tree: LightTreeContext, expression: LighterASTNode): LighterASTNode? {
        var current: LighterASTNode? = expression
        while (current != null && current.tokenType in EXPRESSION_CHAIN_TYPES) {
            val parent = tree.parent(current)
            if (parent == null || (parent.tokenType != KtNodeTypes.BINARY_EXPRESSION && parent.tokenType != KtNodeTypes.PARENTHESIZED)) {
                return deparenthesize(tree, current)
            }
            current = parent
        }
        return null
    }

    private fun deparenthesize(tree: LightTreeContext, node: LighterASTNode): LighterASTNode {
        var current = node
        while (current.tokenType == KtNodeTypes.PARENTHESIZED) {
            val inner = tree.children(current).firstOrNull {
                !tree.isWhitespaceOrComment(it) && it.tokenType != KtTokens.LPAR && it.tokenType != KtTokens.RPAR
            } ?: break
            current = inner
        }
        return current
    }

    private fun binaryOperands(tree: LightTreeContext, node: LighterASTNode): Pair<LighterASTNode, LighterASTNode>? {
        if (node.tokenType != KtNodeTypes.BINARY_EXPRESSION) return null
        val significant = tree.children(node).filterNot { tree.isWhitespaceOrComment(it) }
        if (significant.size < 3) return null
        return significant.first() to significant.last()
    }

    private fun firstNonParenthesizedParent(tree: LightTreeContext, node: LighterASTNode): LighterASTNode? {
        var current = tree.parent(node)
        while (current != null && current.tokenType == KtNodeTypes.PARENTHESIZED) {
            current = tree.parent(current)
        }
        return current
    }

    private fun findParentOfType(
        tree: LightTreeContext,
        node: LighterASTNode,
        targetType: IElementType,
    ): LighterASTNode? {
        var current = tree.parent(node)
        while (current != null) {
            if (current.tokenType == targetType) return current
            current = tree.parent(current)
        }
        return null
    }

    private fun calleeText(tree: LightTreeContext, callNode: LighterASTNode): String? {
        val callee = tree.children(callNode).firstOrNull { !tree.isWhitespaceOrComment(it) } ?: return null
        return tree.textOf(callee)
    }

    companion object {
        private val REGEX_FOR_ESCAPE_CHARS = """\\[t"\\n]""".toRegex()
        private val RAW_STRING_EXPRESSIBLE_ESCAPES = setOf("\\n", "\\t", "\\\"", "\\\\", "\\$", "\\'")
        private val listOfAllowedMethod = listOf(
            "replaceIndent",
            "prependIndent",
        )
        private val regexForOnlyQuotes = """"(?:\\")*"""".toRegex()
        private val EXPRESSION_CHAIN_TYPES = setOf(
            KtNodeTypes.BINARY_EXPRESSION,
            KtNodeTypes.PARENTHESIZED,
            KtNodeTypes.STRING_TEMPLATE,
        )
    }
}
