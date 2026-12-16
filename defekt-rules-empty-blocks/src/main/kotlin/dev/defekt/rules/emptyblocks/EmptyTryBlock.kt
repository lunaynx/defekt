package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.fir.expressions.FirTryExpression

/**
 * Reports empty `try` blocks. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.6.0")
class EmptyTryBlock(config: Config) : EmptyRule(config) {

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        super.visitTryExpression(tryExpression)
        checkBlock(tryExpression.tryBlock)
    }
}
