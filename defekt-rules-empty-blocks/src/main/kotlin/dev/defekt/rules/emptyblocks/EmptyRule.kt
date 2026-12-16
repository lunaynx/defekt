package dev.defekt.rules.emptyblocks

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.hasComments
import dev.defekt.fir.utils.isCommentNode
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Rule to detect empty blocks of code.
 */
// abstract base shared by all empty-block rules and not meant to be instantiated directly
@Suppress("AbstractClassCanBeConcreteClass")
abstract class EmptyRule(
    config: Config,
    description: String = "Empty block of code detected. As they serve no purpose they should be removed.",
    private val findingMessage: String = "This empty block of code can be removed.",
) : Rule(
    config,
    description,
) {

    /**
     * Reports [findingMessage] if [block] is a real empty `{}` block without comments.
     */
    protected fun checkBlock(block: FirBlock?) {
        val source = block?.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        checkBlockNode(source.lighterASTNode)
    }

    /**
     * Reports [findingMessage] if LightTree [node] is an empty `BLOCK` without statements or comments.
     */
    protected fun checkBlockNode(node: LighterASTNode?) {
        if (node == null || node.tokenType != KtNodeTypes.BLOCK) return
        val tree = lightTree ?: return
        if (tree.hasComments(node)) return
        val hasContent = tree.children(node).any { child ->
            val type = child.tokenType
            type != KtTokens.LBRACE &&
                type != KtTokens.RBRACE &&
                type != KtTokens.WHITE_SPACE &&
                type != TokenType.WHITE_SPACE &&
                type != KtTokens.SEMICOLON &&
                !tree.isCommentNode(child)
        }
        if (!hasContent) {
            report(Finding(Entity.from(node, fileContext), findingMessage))
        }
    }

    /**
     * Invokes [reportBlock] when [ifNode] is immediately followed by a lone semicolon sibling.
     */
    protected fun checkForLoneSemicolon(ifNode: LighterASTNode, reportBlock: (LighterASTNode) -> Unit) {
        val tree = lightTree ?: return
        var sibling = tree.nextSibling(ifNode)
        while (sibling != null && (sibling.tokenType == KtTokens.WHITE_SPACE || sibling.tokenType == TokenType.WHITE_SPACE)) {
            sibling = tree.nextSibling(sibling)
        }
        if (sibling?.tokenType == KtTokens.SEMICOLON) {
            reportBlock(ifNode)
        }
    }
}
