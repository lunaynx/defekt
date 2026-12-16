package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Turn on this rule to flag `require` calls for not-null check that can be replaced with a `requireNotNull` call.
 *
 * <noncompliant>
 * require(x != null)
 * </noncompliant>
 *
 * <compliant>
 * requireNotNull(x)
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseRequireNotNull(config: Config) :
    Rule(
        config,
        "Use requireNotNull() instead of require() for checking not-null."
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        if (functionCall.calleeSymbol()?.callableId != requireFunctionCallableId) return
        val rawFirstArg = functionCall.argumentListExpressions().firstOrNull() ?: return
        val firstArg = (rawFirstArg as? FirWrappedArgumentExpression)?.expression ?: rawFirstArg
        if (firstArg is FirEqualityOperatorCall &&
            firstArg.operation == FirOperation.NOT_EQ &&
            firstArg.arguments.any { it.isNullLiteral }
        ) {
            report(functionCall, description)
        }
    }

    companion object {
        private val requireFunctionCallableId =
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("require"))
    }
}
