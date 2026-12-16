package dev.defekt.rules.exceptions

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isCallTo
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * This rule reports all exceptions of the type `NotImplementedError` that are thrown. It also reports all `TODO(..)`
 * functions.
 * These indicate that functionality is still under development and will not work properly. Both of these should only
 * serve as temporary declarations and should not be put into production environments.
 *
 * <noncompliant>
 * fun foo() {
 *     throw NotImplementedError()
 * }
 *
 * fun todo() {
 *     TODO("")
 * }
 * </noncompliant>
 */
class NotImplementedDeclaration(config: Config) :
    Rule(
        config,
        "The NotImplementedDeclaration should only be used when a method stub is necessary. " +
            "This defers the development of the functionality of this function. " +
            "Hence, the `NotImplementedDeclaration` should only serve as a temporary declaration. " +
            "Before releasing, this type of declaration should be removed.",
    ) {

    override fun visitThrowExpression(throwExpression: FirThrowExpression) {
        val thrownCall = throwExpression.exception as? FirFunctionCall
        if (thrownCall != null &&
            (thrownCall.resolvedType.fqName == "kotlin.NotImplementedError" ||
                thrownCall.calleeReference.name.asString() == "NotImplementedError")
        ) {
            report(throwExpression, description)
        }
        visitElement(throwExpression)
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        val isTodo = functionCall.isCallTo("kotlin.TODO") ||
            (functionCall.calleeSymbol() == null && functionCall.calleeReference.name.asString() == "TODO")
        if (isTodo) {
            val size = functionCall.argumentListExpressions().size
            if (size == 0 || size == 1) {
                report(functionCall, description)
            }
        }
        visitElement(functionCall)
    }
}
