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
 * Reports empty `else` blocks. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyElseBlock(config: Config) : EmptyRule(config) {

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType != KtNodeTypes.IF) return@walk
            val elseBranch = tree.firstChildOfType(node, KtNodeTypes.ELSE)
            val elseExpr = elseBranch?.let { branch ->
                tree.children(branch).firstOrNull { !tree.isWhitespaceOrComment(it) }
            }
            if (elseExpr != null) {
                checkBlockNode(elseExpr)
            } else if (tree.firstChildOfType(node, KtTokens.ELSE_KEYWORD) != null) {
                checkForLoneSemicolon(node) { ifNode ->
                    report(
                        Finding(
                            Entity.from(ifNode, fileContext),
                            "This else block is empty and can be removed.",
                        )
                    )
                }
            }
        }
    }
}
