package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Reports empty `for` loops. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyForBlock(config: Config) : EmptyRule(config) {

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType != KtNodeTypes.FOR) return@walk
            val body = tree.firstChildOfType(node, KtNodeTypes.BODY) ?: return@walk
            val block = tree.firstChildOfType(body, KtNodeTypes.BLOCK)
            checkBlockNode(block)
        }
    }
}
