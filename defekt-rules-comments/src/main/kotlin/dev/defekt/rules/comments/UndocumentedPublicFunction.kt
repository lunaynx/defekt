package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.kdocFor
import dev.defekt.rules.comments.internal.isPublicInherited
import dev.defekt.rules.comments.internal.isPublicNotOverridden
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule will report any public function which does not have the required documentation.
 * If the codebase should have documentation on all public functions enable this rule to enforce this.
 * Overridden functions are excluded by this rule.
 */
class UndocumentedPublicFunction(config: Config) : Rule(config, "Public functions require documentation.") {

    @Configuration("if protected functions should be searched")
    private val searchProtectedFunction: Boolean by config(false)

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
        if (namedFunction.isLocal || namedFunction.source?.kind != KtRealSourceElementKind) {
            super.visitNamedFunction(namedFunction)
            return
        }

        if (lightTree?.kdocFor(namedFunction) == null && namedFunction.shouldBeDocumented()) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "The function ${namedFunction.name.asString()} is missing documentation.",
                )
            )
        }
        super.visitNamedFunction(namedFunction)
    }

    private fun FirNamedFunction.shouldBeDocumented(): Boolean =
        enclosingClasses.isPublicInherited(searchProtectedFunction) &&
            isPublicNotOverridden(searchProtectedFunction)
}
