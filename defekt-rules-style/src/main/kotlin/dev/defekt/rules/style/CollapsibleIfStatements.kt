package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule detects `if` statements which can be collapsed. This can reduce nesting and help improve readability.
 *
 * However, carefully consider whether merging the if statements actually improves readability, as collapsing the
 * statements may hide some edge cases from the reader.
 *
 * <noncompliant>
 * val i = 1
 * if (i > 0) {
 *     if (i < 5) {
 *         println(i)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * val i = 1
 * if (i > 0 && i < 5) {
 *     println(i)
 * }
 * </compliant>
 */
class CollapsibleIfStatements(config: Config) :
    Rule(
        config,
        "Two if statements which could be collapsed were detected. " +
            "These statements can be merged to improve readability.",
    ) {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.IF && isNotElseIfOrElse(tree, node) && hasOneIfExpression(tree, node)) {
                report(Finding(Entity.from(node, fileContext), description))
            }
        }
    }

    private fun isNotElseIfOrElse(tree: LightTreeContext, expression: LighterASTNode): Boolean {
        if (tree.firstChildOfType(expression, KtNodeTypes.ELSE) != null) return false
        val parentType = tree.parent(expression)?.tokenType
        return parentType != KtNodeTypes.THEN &&
            parentType != KtNodeTypes.ELSE &&
            parentType != KtNodeTypes.BODY
    }

    private fun hasOneIfExpression(tree: LightTreeContext, expression: LighterASTNode): Boolean {
        val thenContainer = tree.firstChildOfType(expression, KtNodeTypes.THEN) ?: return false
        val thenBody = tree.children(thenContainer).firstOrNull { !tree.isWhitespaceOrComment(it) } ?: return false
        if (thenBody.tokenType != KtNodeTypes.BLOCK) return false

        val singleStatement = tree.children(thenBody)
            .filter { child ->
                !tree.isWhitespaceOrComment(child) &&
                    child.tokenType != KtTokens.LBRACE &&
                    child.tokenType != KtTokens.RBRACE &&
                    child.tokenType != KtTokens.SEMICOLON
            }
            .singleOrNull()
        return singleStatement != null &&
            singleStatement.tokenType == KtNodeTypes.IF &&
            tree.firstChildOfType(singleStatement, KtNodeTypes.ELSE) == null
    }
}
