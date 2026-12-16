package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop

/**
 * Reports empty `while` expressions. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyWhileBlock(config: Config) : EmptyRule(config) {

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        super.visitWhileLoop(whileLoop)
        val source = whileLoop.source ?: return
        if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.WHILE) return
        checkBlock(whileLoop.block)
    }
}
