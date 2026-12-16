package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Verifies implementations of the Iterator interface.
 * The hasNext() method of an Iterator implementation should not have any side effects.
 * This rule reports implementations that call the next() method of the Iterator inside the hasNext() method.
 *
 * <noncompliant>
 * class MyIterator : Iterator<String> {
 *
 *     override fun hasNext(): Boolean {
 *         return next() != null
 *     }
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.2.0")
class IteratorHasNextCallsNextMethod(config: Config) :
    Rule(
        config,
        "The `hasNext()` method of an Iterator implementation should not call the `next()` method. " +
            "The state of the iterator should not be changed inside the `hasNext()` method. " +
            "The `hasNext()` method is not supposed to have any side effects.",
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        checkIteratorClass(regularClass)
        super.visitRegularClass(regularClass)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        checkIteratorClass(anonymousObject)
        super.visitAnonymousObject(anonymousObject)
    }

    // inspecting direct member declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun checkIteratorClass(firClass: FirClass) {
        if (!firClass.implementsIterator()) return
        val hasNextMethod = firClass.declarations
            .filterIsInstance<FirNamedFunction>()
            .firstOrNull { it.name.asString() == "hasNext" && it.valueParameters.isEmpty() }
            ?: return
        if (callsNextMethod(hasNextMethod)) {
            report(
                Finding(
                    Entity.atName(firClass, fileContext),
                    "Calling hasNext() on an Iterator should " +
                        "have no side-effects. Calling next() is a side effect.",
                )
            )
        }
    }

    private fun FirClass.implementsIterator(): Boolean =
        superTypeRefs.any { typeRef ->
            val classId = typeRef.coneTypeOrNull?.classId
            classId == StandardClassIds.Iterator || classId?.shortClassName?.asString() == "Iterator"
        }

    private fun callsNextMethod(method: FirNamedFunction): Boolean {
        val body = method.body ?: return false
        var found = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    if (functionCall.calleeReference.name.asString() == "next") {
                        found = true
                    } else if (!found) {
                        super.visitFunctionCall(functionCall)
                    }
                }
            }
        )
        return found
    }
}
