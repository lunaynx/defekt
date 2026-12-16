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
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Reports implementations of the `Iterator` interface which do not throw a NoSuchElementException in the
 * implementation of the next() method. When there are no more elements to return an Iterator should throw a
 * NoSuchElementException.
 *
 * See: https://docs.oracle.com/javase/7/docs/api/java/util/Iterator.html#next()
 *
 * <noncompliant>
 * class MyIterator : Iterator<String> {
 *
 *     override fun next(): String {
 *         return ""
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class MyIterator : Iterator<String> {
 *
 *     override fun next(): String {
 *         if (!this.hasNext()) {
 *             throw NoSuchElementException()
 *         }
 *         // ...
 *     }
 * }
 *
 * class MyListIterator(private val values: List<String>) : Iterator<String> {
 *
 *     override fun hasNext(): Boolean = values.isNotEmpty()
 *
 *     override fun next(): String = values.first()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class IteratorNotThrowingNoSuchElementException(config: Config) :
    Rule(
        config,
        "The `next()` method of an `Iterator` implementation should throw a `NoSuchElementException` " +
            "when there are no more elements to return.",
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
        val nextMethod = firClass.declarations
            .filterIsInstance<FirNamedFunction>()
            .firstOrNull { it.name.asString() == "next" && it.valueParameters.isEmpty() }
            ?: return
        if (!nextMethod.throwsNoSuchElementException()) {
            report(
                Finding(
                    Entity.atName(firClass, fileContext),
                    "This implementation of Iterator does not correctly implement the next() method as " +
                        "it doesn't throw a NoSuchElementException when no elements remain in the Iterator.",
                )
            )
        }
    }

    private fun FirClass.implementsIterator(): Boolean =
        superTypeRefs.any { typeRef ->
            val classId = typeRef.coneTypeOrNull?.classId
            classId == StandardClassIds.Iterator || classId?.shortClassName?.asString() == "Iterator"
        }

    private fun FirNamedFunction.throwsNoSuchElementException(): Boolean {
        val body = body ?: return false
        var found = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    if (isNoSuchElementExpression(throwExpression)) {
                        found = true
                    } else if (!found) {
                        super.visitThrowExpression(throwExpression)
                    }
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    if (functionCall.calleeReference.name.asString() in THROWING_STDLIB_CALLS) {
                        found = true
                    } else if (!found) {
                        super.visitFunctionCall(functionCall)
                    }
                }
            }
        )
        return found
    }

    private fun isNoSuchElementExpression(expression: FirThrowExpression): Boolean {
        val thrown = expression.exception
        if (thrown.resolvedType.classId?.shortClassName?.asString() == "NoSuchElementException") {
            return true
        }
        return (thrown as? FirFunctionCall)?.calleeReference?.name?.asString() == "NoSuchElementException"
    }

    private companion object {
        private val THROWING_STDLIB_CALLS = setOf("first", "last", "removeFirst", "removeLast", "single")
    }
}
