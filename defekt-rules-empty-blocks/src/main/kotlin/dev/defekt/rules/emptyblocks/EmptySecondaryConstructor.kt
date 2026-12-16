package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirConstructor

/**
 * Reports empty secondary constructors. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptySecondaryConstructor(config: Config) : EmptyRule(config) {

    override fun visitConstructor(constructor: FirConstructor) {
        super.visitConstructor(constructor)
        if (constructor.isPrimary) return
        val source = constructor.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val blockNode = lightTree?.firstChildOfType(source.lighterASTNode, KtNodeTypes.BLOCK)
        checkBlockNode(blockNode)
    }
}
