package dev.defekt.rules.style.optional

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.metrics.linesOfCode
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule detects multi-line `for` and `while` loops which do not have braces.
 * Adding braces would improve readability and avoid possible errors.
 *
 * <noncompliant>
 * for (i in 0..10)
 *     println(i)
 *
 * while (true)
 *     println("Hello, world")
 *
 * do
 *     println("Hello, world")
 * while (true)
 * </noncompliant>
 *
 * <compliant>
 * for (i in 0..10) {
 *     println(i)
 * }
 *
 * for (i in 0..10) println(i)
 *
 * while (true) {
 *     println("Hello, world")
 * }
 *
 * while (true) println("Hello, world")
 *
 * do {
 *     println("Hello, world")
 * } while (true)
 *
 * do println("Hello, world") while (true)
 * </compliant>
 */
class MandatoryBracesLoops(config: Config) :
    Rule(
        config,
        "A multi-line loop was found that does not have braces. " +
            "These should be added to improve readability.",
    ) {

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        val tree = lightTree
        val source = whileLoop.source
        if (tree != null && source != null) {
            val node = source.lighterASTNode
            if (node.tokenType == KtNodeTypes.FOR || node.tokenType == KtNodeTypes.WHILE) {
                checkForOrWhile(tree, whileLoop, node)
            }
        }
        super.visitWhileLoop(whileLoop)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        val tree = lightTree
        val source = doWhileLoop.source
        if (tree != null && source != null) {
            val node = source.lighterASTNode
            if (node.tokenType == KtNodeTypes.DO_WHILE) {
                checkDoWhile(tree, doWhileLoop, node)
            }
        }
        super.visitDoWhileLoop(doWhileLoop)
    }

    private fun checkForOrWhile(tree: LightTreeContext, loop: FirLoop, node: LighterASTNode) {
        val bodyContainer = tree.firstChildOfType(node, KtNodeTypes.BODY)
        if (isBlockBody(tree, bodyContainer)) return

        val children = tree.children(node)
        val rparIndex = children.indexOfFirst { it.tokenType == KtTokens.RPAR }
        if (rparIndex < 0) return

        val hasNewlineAfterHeader = children.subList(rparIndex + 1, children.size)
            .any { isWhitespaceWithNewline(tree, it) }
        if (hasNewlineAfterHeader) {
            reportLoopBody(loop, bodyContainer ?: node)
        }
    }

    private fun checkDoWhile(tree: LightTreeContext, loop: FirDoWhileLoop, node: LighterASTNode) {
        val bodyContainer = tree.firstChildOfType(node, KtNodeTypes.BODY)
        if (isBlockBody(tree, bodyContainer) || tree.linesOfCode(node) <= 1) return

        val hasNewlineBeforeWhile = tree.children(node)
            .takeWhile { it.tokenType != KtTokens.WHILE_KEYWORD }
            .any { isWhitespaceWithNewline(tree, it) }
        if (hasNewlineBeforeWhile) {
            reportLoopBody(loop, bodyContainer ?: node)
        }
    }

    private fun reportLoopBody(loop: FirLoop, targetNode: LighterASTNode) {
        val entity = Entity(
            signature = fileContext.signatureOf(targetNode),
            location = fileContext.locationOf(targetNode),
            source = fileContext.sourceElementOf(targetNode),
            element = loop,
        )
        report(Finding(entity, description))
    }

    private fun isBlockBody(tree: LightTreeContext, bodyContainer: LighterASTNode?): Boolean {
        if (bodyContainer == null) return false
        val bodyExpr = tree.children(bodyContainer).firstOrNull { !tree.isWhitespaceOrComment(it) }
        return bodyExpr?.tokenType == KtNodeTypes.BLOCK
    }

    private fun isWhitespaceWithNewline(tree: LightTreeContext, node: LighterASTNode): Boolean =
        (node.tokenType == KtTokens.WHITE_SPACE || node.tokenType == TokenType.WHITE_SPACE) &&
            tree.textOf(node).contains('\n')
}
