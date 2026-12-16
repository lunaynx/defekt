package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.resolvedCallableSymbol
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Exceptions should not be wrapped inside the same exception type and then rethrown. Prefer wrapping exceptions in more
 * meaningful exception types.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch (e: IllegalStateException) {
 *         throw IllegalStateException(e) // rethrows the same exception
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch (e: IllegalStateException) {
 *         throw MyException(e)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class ThrowingNewInstanceOfSameException(config: Config) :
    Rule(
        config,
        "Avoid catch blocks that rethrow a caught exception wrapped inside a new instance of the same exception.",
    ) {

    override fun visitCatch(catch: FirCatch) {
        val paramSymbol = catch.parameter.symbol
        val catchType = catch.parameter.returnTypeRef.coneTypeOrNull
        val typeText = lightTree?.sourceTextOf(catch.parameter.returnTypeRef)
        var matchingThrow: FirThrowExpression? = null

        catch.block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (matchingThrow == null) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    val thrownCall = throwExpression.exception as? FirFunctionCall
                    if (thrownCall != null &&
                        createsSameExceptionType(thrownCall, catchType, typeText) &&
                        hasSameExceptionParameter(thrownCall, paramSymbol)
                    ) {
                        matchingThrow = throwExpression
                    }
                    visitElement(throwExpression)
                }
            },
        )

        matchingThrow?.let { report(it, description) }
        visitElement(catch)
    }

    private fun createsSameExceptionType(
        thrownCall: FirFunctionCall,
        catchType: ConeKotlinType?,
        typeText: String?,
    ): Boolean =
        (catchType != null && thrownCall.resolvedType.classId == catchType.classId) ||
            (typeText != null && thrownCall.calleeReference.name.asString() == typeText)

    private fun hasSameExceptionParameter(
        thrownCall: FirFunctionCall,
        paramSymbol: FirPropertySymbol,
    ): Boolean {
        val args = thrownCall.argumentListExpressions()
        if (args.size != 1) return false
        val arg = when (val first = args.single()) {
            is FirSmartCastExpression -> first.originalExpression
            else -> first
        }
        return (arg as? FirPropertyAccessExpression)?.resolvedCallableSymbol() == paramSymbol
    }
}
