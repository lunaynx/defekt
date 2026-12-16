package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * This rule reports functions which should never throw an exception. If a function exists that does throw
 * an exception it will be reported. By default, this rule checks `toString`, `hashCode`, `equals` and
 * `finalize`. This rule is configurable via the `methodNames` configuration to change the list of functions which
 * should not throw any exceptions.
 *
 * <noncompliant>
 * class Foo {
 *
 *     override fun toString(): String {
 *         throw IllegalStateException() // exception should not be thrown here
 *     }
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.16.0")
class ExceptionRaisedInUnexpectedLocation(config: Config) :
    Rule(config, "This method is not expected to throw exceptions. This can cause weird behavior.") {

    @Configuration("methods which should not throw exceptions")
    private val methodNames: List<String> by config(
        listOf(
            "equals",
            "finalize",
            "hashCode",
            "toString",
        ),
    )

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (isPotentialMethod(namedFunction) && hasThrowExpression(namedFunction.body)) {
            report(Finding(Entity.atName(namedFunction, fileContext), description))
        }
        visitElement(namedFunction)
    }

    private fun isPotentialMethod(function: FirNamedFunction): Boolean =
        methodNames.any { function.name.asString() == it }

    private fun hasThrowExpression(element: FirElement?): Boolean {
        if (element == null) return false
        var found = false
        element.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    found = true
                }
            },
        )
        return found
    }
}
