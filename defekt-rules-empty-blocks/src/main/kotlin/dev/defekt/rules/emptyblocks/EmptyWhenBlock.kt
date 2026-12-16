package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression

/**
 * Reports empty `when` expressions. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyWhenBlock(config: Config) : EmptyRule(config) {

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)
        val source = whenExpression.source ?: return
        if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.WHEN) return
        val tree = lightTree ?: return
        if (tree.childrenOfType(source.lighterASTNode, KtNodeTypes.WHEN_ENTRY).isEmpty()) {
            report(Finding(Entity.from(whenExpression, fileContext), "This when block is empty."))
        }
    }
}
