package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition

/**
 * `if` expressions that either check for not-null and return `null` in the false case or check for `null` and returns
 * `null` in the truthy case are better represented as `?.let {}` blocks.
 *
 * <noncompliant>
 * if (x != null) { transform(x) } else null
 * if (x == null) null else y
 * </noncompliant>
 *
 * <compliant>
 * x?.let { transform(it) }
 * x?.let { y }
 * </compliant>
 */
class UseLet(config: Config) :
    Rule(config, "Use `?.let {}` instead of if/else with a null block when checking for nullable values") {

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)
        if (!whenExpression.isIfExpression) return

        val thenBranch = whenExpression.branches.firstOrNull() ?: return
        val elseBranch = whenExpression.branches.getOrNull(1)?.takeIf { it.condition is FirElseIfTrueCondition }
        val condition = thenBranch.condition as? FirEqualityOperatorCall ?: return
        if (condition.arguments.none { it.isNullLiteral }) return

        if (condition.operation == FirOperation.EQ && thenBranch.isSingleNullLiteral()) {
            report(whenExpression, description)
        } else if (condition.operation == FirOperation.NOT_EQ && elseBranch?.isSingleNullLiteral() == true) {
            report(whenExpression, description)
        }
    }

    private fun FirWhenBranch.isSingleNullLiteral(): Boolean =
        result.statements.singleOrNull()?.isNullLiteral == true
}
