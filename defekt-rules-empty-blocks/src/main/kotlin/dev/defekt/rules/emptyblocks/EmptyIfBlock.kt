package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports empty `if` blocks. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyIfBlock(config: Config) : EmptyRule(config) {

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType != KtNodeTypes.IF) return@walk
            val thenBranch = tree.firstChildOfType(node, KtNodeTypes.THEN)
            val thenExpr = thenBranch?.let { branch ->
                tree.children(branch).firstOrNull { !tree.isWhitespaceOrComment(it) }
            }
            if (thenExpr != null) {
                checkBlockNode(thenExpr)
            } else if (tree.firstChildOfType(node, KtTokens.ELSE_KEYWORD) == null) {
                checkForLoneSemicolon(node) { ifNode ->
                    report(
                        Finding(
                            Entity.from(ifNode, fileContext),
                            "This if block is empty and can be removed.",
                        )
                    )
                }
            }
        }
    }
}
