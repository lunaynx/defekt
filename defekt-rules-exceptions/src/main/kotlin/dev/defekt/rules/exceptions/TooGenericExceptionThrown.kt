package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression

/**
 * This rule reports thrown exceptions that have a type that is too generic. It should be preferred to throw specific
 * exceptions to the case that has currently occurred.
 *
 * <noncompliant>
 * fun foo(bar: Int) {
 *     if (bar < 1) {
 *         throw Exception() // too generic exception thrown here
 *     }
 *     // ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(bar: Int) {
 *     if (bar < 1) {
 *         throw IllegalArgumentException("bar must be greater than zero")
 *     }
 *     // ...
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class TooGenericExceptionThrown(config: Config) :
    Rule(
        config,
        "The thrown exception is too generic. Prefer throwing project specific exceptions to handle error cases.",
    ) {

    @Configuration("exceptions which are too generic and should not be thrown")
    private val exceptionNames: Set<String> by config(
        listOf(
            "Error",
            "Exception",
            "RuntimeException",
            "Throwable",
        ),
    ) { it.toSet() }

    override fun visitThrowExpression(throwExpression: FirThrowExpression) {
        val calleeName = (throwExpression.exception as? FirFunctionCall)?.calleeReference?.name?.asString()
        if (calleeName != null && calleeName in exceptionNames) {
            report(
                throwExpression,
                "$calleeName is a too generic Exception. " +
                    "Prefer throwing specific exceptions that indicate a specific error case.",
            )
        }
        visitElement(throwExpression)
    }
}
