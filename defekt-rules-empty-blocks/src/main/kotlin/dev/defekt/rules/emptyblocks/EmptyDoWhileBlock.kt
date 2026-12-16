package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop

/**
 * Reports empty `do`/`while` loops. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyDoWhileBlock(config: Config) : EmptyRule(config) {

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        super.visitDoWhileLoop(doWhileLoop)
        checkBlock(doWhileLoop.block)
    }
}
