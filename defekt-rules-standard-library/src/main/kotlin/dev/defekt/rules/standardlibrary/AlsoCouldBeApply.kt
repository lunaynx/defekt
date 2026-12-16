package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.arguments

/**
 * Detects when an `also` block contains only `it`-started expressions.
 *
 * By refactoring the `also` block to an `apply` block makes it so that all `it`s can be removed
 * thus making the block more concise and easier to read.
 *
 * <noncompliant>
 * Buzz().also {
 *     it.init()
 *     it.block()
 * }
 * </noncompliant>
 *
 * <compliant>
 * Buzz().apply {
 *     init()
 *     block()
 * }
 *
 * // Also compliant
 * fun foo(a: Int): Int {
 *     return a.also { println(it) }
 * }
 * </compliant>
 */
class AlsoCouldBeApply(config: Config) :
    Rule(config, "When an `also` block contains only `it`-started expressions, simplify it to the `apply` block.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeReference.name.asString() != "also") return
        val lambda = (functionCall.argumentList.arguments.singleOrNull() as? FirAnonymousFunctionExpression)
            ?.anonymousFunction
            ?.takeIf { it.isLambda }
            ?: return
        val statements = lambda.body?.statements.orEmpty().ifEmpty { return }
        if (statements.all(::isItStartedQualifiedExpression)) {
            val calleeSource = functionCall.calleeReference.source
            if (calleeSource != null) {
                report(calleeSource, description)
            } else {
                report(functionCall, description)
            }
        }
    }

    private fun isItStartedQualifiedExpression(statement: FirElement): Boolean {
        val expression = if (statement is FirReturnExpression && statement.source?.kind is KtFakeSourceElementKind) {
            statement.result
        } else {
            statement
        }
        val receiver = when (expression) {
            is FirQualifiedAccessExpression -> expression.explicitReceiver
            is FirSafeCallExpression -> expression.receiver
            is FirVariableAssignment -> (expression.lValue as? FirQualifiedAccessExpression)?.explicitReceiver
            else -> null
        } ?: return false
        if (receiver !is FirPropertyAccessExpression || receiver.explicitReceiver != null) return false
        val text = lightTree?.sourceTextOf(receiver)
        return if (text != null) text == "it" else receiver.calleeReference.name.asString() == "it"
    }
}
