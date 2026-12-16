package dev.defekt.rules.style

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
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Requires that all chained calls are placed on a new line if a preceding one is.
 *
 * <noncompliant>
 * foo()
 *     .bar().baz()
 * </noncompliant>
 *
 * <compliant>
 * foo().bar().baz()
 *
 * foo()
 *     .bar()
 *     .baz()
 * </compliant>
 */
class CascadingCallWrapping(config: Config) :
    Rule(config, "If a chained call is wrapped to a new line, subsequent chained calls should be as well.") {

    @Configuration("require trailing elvis expressions to be wrapped on a new line")
    private val includeElvis: Boolean by config(true)

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            when (node.tokenType) {
                KtNodeTypes.DOT_QUALIFIED_EXPRESSION,
                KtNodeTypes.SAFE_ACCESS_EXPRESSION,
                -> checkExpression(tree, node)

                KtNodeTypes.BINARY_EXPRESSION -> {
                    if (includeElvis && isElvisExpression(tree, node)) {
                        checkExpression(tree, node)
                    }
                }
            }
        }
    }

    private fun checkExpression(tree: LightTreeContext, expression: LighterASTNode) {
        val parts = extractParts(tree, expression) ?: return
        if (!containsNewline(tree, parts) && receiverContainsNewline(tree, parts.lhs)) {
            val callTextOrEmpty = " `${tree.textOf(parts.rhs)}`"
            report(
                Finding(
                    entity = toErrorReportEntity(tree, expression, parts),
                    message = "Chained call$callTextOrEmpty should be wrapped to a new line since preceding calls were.",
                ),
            )
        }
    }

    private fun isElvisExpression(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val opRef = tree.firstChildOfType(node, KtNodeTypes.OPERATION_REFERENCE) ?: return false
        return tree.firstChildOfType(opRef, KtTokens.ELVIS) != null
    }

    private fun extractParts(tree: LightTreeContext, node: LighterASTNode): ChainParts? {
        val children = tree.children(node).filterNot { tree.isWhitespaceOrComment(it) }
        val opIndex = when (node.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION ->
                children.indexOfFirst { it.tokenType == KtTokens.DOT }

            KtNodeTypes.SAFE_ACCESS_EXPRESSION ->
                children.indexOfFirst { it.tokenType == KtTokens.SAFE_ACCESS }

            KtNodeTypes.BINARY_EXPRESSION -> {
                if (!isElvisExpression(tree, node)) return null
                children.indexOfFirst { it.tokenType == KtNodeTypes.OPERATION_REFERENCE }
            }

            else -> return null
        }
        if (opIndex <= 0 || opIndex >= children.lastIndex) return null
        return ChainParts(
            lhs = children[opIndex - 1],
            operator = children[opIndex],
            rhs = children[opIndex + 1],
        )
    }

    private fun containsNewline(tree: LightTreeContext, parts: ChainParts): Boolean {
        val receiverEnd = tree.endOffset(parts.lhs)
        val selectorStart = tree.startOffset(parts.rhs)
        val text = tree.sourceText
        return (receiverEnd..<selectorStart).any { it in text.indices && text[it] == '\n' }
    }

    private fun receiverContainsNewline(tree: LightTreeContext, lhs: LighterASTNode): Boolean =
        when (lhs.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION,
            KtNodeTypes.SAFE_ACCESS_EXPRESSION,
            -> extractParts(tree, lhs)?.let { containsNewline(tree, it) } == true

            KtNodeTypes.POSTFIX_EXPRESSION,
            KtNodeTypes.PREFIX_EXPRESSION,
            -> {
                val base = tree.children(lhs).firstOrNull { child ->
                    !tree.isWhitespaceOrComment(child) && child.tokenType != KtNodeTypes.OPERATION_REFERENCE
                }
                base != null &&
                    (
                        base.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                            base.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
                        ) &&
                    extractParts(tree, base)?.let { containsNewline(tree, it) } == true
            }

            else -> false
        }

    private fun toErrorReportEntity(
        tree: LightTreeContext,
        expression: LighterASTNode,
        parts: ChainParts,
    ): Entity =
        when (expression.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION,
            KtNodeTypes.SAFE_ACCESS_EXPRESSION,
            -> Entity.from(parts.rhs, fileContext)

            KtNodeTypes.BINARY_EXPRESSION -> {
                val location = fileContext.locationOf(
                    startOffset = tree.startOffset(parts.operator),
                    endOffset = tree.endOffset(parts.rhs),
                )
                Entity(
                    signature = fileContext.signatureOf(expression),
                    location = location,
                    source = fileContext.sourceElementOf(expression),
                    element = null,
                )
            }

            else -> Entity.from(expression, fileContext)
        }

    private data class ChainParts(
        val lhs: LighterASTNode,
        val operator: LighterASTNode,
        val rhs: LighterASTNode,
    )
}
