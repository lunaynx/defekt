package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.types.ConstantValueKind

/**
 * Reports ranges which are empty.
 * This might be a bug if it is used for instance as a loop condition. This loop will never be triggered then.
 * This might be due to invalid ranges like (10..9) which will cause the loop to never be entered.
 *
 * <noncompliant>
 * for (i in 2..1) {}
 * for (i in 1 downTo 2) {}
 *
 * val range1 = 2 until 1
 * val range2 = 2 until 2
 * </noncompliant>
 *
 * <compliant>
 * for (i in 2..2) {}
 * for (i in 2 downTo 2) {}
 *
 * val range = 2 until 3
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class InvalidRange(config: Config) :
    Rule(config, "If a for loops condition is false before the first iteration, the loop will never get executed.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.isInvalidLoopRange()) {
            report(functionCall, "This loop will never be executed due to its expression.")
        }
        super.visitFunctionCall(functionCall)
    }

    private fun FirFunctionCall.isInvalidLoopRange(): Boolean {
        if (source?.elementType != KtNodeTypes.BINARY_EXPRESSION) return false
        val lower = explicitReceiver?.intLiteralValueOrNull() ?: return false
        val upper = argumentList.arguments.singleOrNull()?.intLiteralValueOrNull() ?: return false
        val name = calleeReference.name.asString()
        return when {
            origin == FirFunctionCallOrigin.Operator && name == "rangeTo" -> lower > upper
            origin == FirFunctionCallOrigin.Infix && name == "downTo" -> lower < upper
            origin == FirFunctionCallOrigin.Infix && name == "until" -> lower >= upper
            origin == FirFunctionCallOrigin.Operator && name == "rangeUntil" -> lower >= upper
            else -> false
        }
    }

    private fun FirExpression.intLiteralValueOrNull(): Int? {
        val literal = this as? FirLiteralExpression ?: return null
        if (literal.kind != ConstantValueKind.Int && literal.kind != ConstantValueKind.IntegerLiteral) {
            return null
        }
        val number = literal.value as? Number ?: return null
        val longValue = number.toLong()
        return if (longValue in Int.MIN_VALUE..Int.MAX_VALUE) longValue.toInt() else null
    }
}
