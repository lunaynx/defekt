package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.config
import dev.defekt.fir.utils.hasBody
import dev.defekt.fir.utils.hasModifier
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports empty functions. Empty blocks of code serve no purpose and should be removed.
 * This rule will not report functions with the override modifier that have a comment as their only body contents
 * (e.g., a `// no-op` comment in an unused listener function).
 *
 * Set the `ignoreOverridden` parameter to `true` to exclude all functions which are overriding other
 * functions from the superclass or from an interface (i.e., functions declared with the override modifier).
 */
@ActiveByDefault(since = "1.0.0")
class EmptyFunctionBlock(config: Config) : EmptyRule(config) {

    @Configuration("Excludes all the overridden functions")
    private val ignoreOverridden: Boolean by config(false)

    private val enclosingClasses = ArrayDeque<FirClass>()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = enclosingClasses.removeLast()
        }
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        enclosingClasses.addLast(anonymousObject)
        try {
            super.visitAnonymousObject(anonymousObject)
        } finally {
            val _ = enclosingClasses.removeLast()
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        if (namedFunction.hasExplicitOpenModifier() || namedFunction.isDefaultInterfaceFunction()) {
            return
        }
        if (ignoreOverridden && namedFunction.isOverride) {
            return
        }
        checkBlock(namedFunction.body)
    }

    // overridden functions are implicitly open in FIR, so check the source modifier explicitly
    private fun FirNamedFunction.hasExplicitOpenModifier(): Boolean {
        val source = source ?: return false
        if (source.kind != KtRealSourceElementKind) return false
        return lightTree?.hasModifier(source.lighterASTNode, KtTokens.OPEN_KEYWORD) == true
    }

    private fun FirNamedFunction.isDefaultInterfaceFunction(): Boolean =
        enclosingClasses.lastOrNull()?.isInterface == true && hasBody
}
