package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isExpect
import dev.defekt.fir.utils.isPublic
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports empty default constructors. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyDefaultConstructor(config: Config) : EmptyRule(config = config) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        // expect and actual classes require an explicit default constructor
        if (regularClass.isExpect || regularClass.isActual) return

        // reading source-declared constructors directly from the current file's FIR class
        @OptIn(DirectDeclarationsAccess::class)
        val constructors = regularClass.declarations.filterIsInstance<FirConstructor>()
        val primary = constructors.firstOrNull { it.isPrimary } ?: return
        val source = primary.source ?: return
        if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.PRIMARY_CONSTRUCTOR) {
            return
        }

        if (hasSuitableSignature(primary) && isNotCalled(constructors)) {
            report(Finding(Entity.from(primary, fileContext), "An empty default constructor can be removed."))
        }
    }

    private fun hasSuitableSignature(constructor: FirConstructor): Boolean =
        constructor.isPublic &&
            constructor.annotations.isEmpty() &&
            constructor.valueParameters.isEmpty()

    private fun isNotCalled(constructors: List<FirConstructor>): Boolean =
        constructors
            .filterNot { it.isPrimary }
            .none { secondary ->
                val delegation = secondary.delegatedConstructor
                delegation != null && delegation.isThis && delegation.argumentList.arguments.isEmpty()
            }
}
