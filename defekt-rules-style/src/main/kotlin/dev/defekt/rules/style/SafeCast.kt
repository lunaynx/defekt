package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition

/**
 * This rule inspects casts and reports casts which could be replaced with safe casts instead.
 *
 * <noncompliant>
 * fun numberMagic(number: Number) {
 *     val i = if (number is Int) number else null
 *     // ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun numberMagic(number: Number) {
 *     val i = number as? Int
 *     // ...
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class SafeCast(config: Config) : Rule(config, "Prefer to use a safe cast instead of if-else-null.") {

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)
        if (!whenExpression.isIfExpression || whenExpression.branches.size != 2) return

        val thenBranch = whenExpression.branches[0]
        val elseBranch = whenExpression.branches[1]
        if (elseBranch.condition !is FirElseIfTrueCondition) return

        val condition = thenBranch.condition as? FirTypeOperatorCall ?: return
        val isNegated = when (condition.operation) {
            FirOperation.IS -> false
            FirOperation.NOT_IS -> true
            else -> return
        }

        val leftHandSide = condition.argumentList.arguments.singleOrNull()?.unwrapSmartCast()
            as? FirPropertyAccessExpression ?: return
        if (!leftHandSide.isSimpleReference()) return

        val identifier = leftHandSide.calleeReference.name.asString()
        val result = if (isNegated) {
            isIfElseNull(elseBranch.result, thenBranch.result, identifier)
        } else {
            isIfElseNull(thenBranch.result, elseBranch.result, identifier)
        }
        if (result) {
            report(Finding(Entity.from(whenExpression, fileContext), "This cast should be replaced with a safe cast: as?"))
        }
    }

    private fun isIfElseNull(thenClause: FirBlock, elseClause: FirBlock, identifier: String): Boolean =
        thenClause.isIdentifier(identifier) && elseClause.isNullConstant()

    private fun FirBlock.isIdentifier(identifier: String): Boolean {
        val singleExpr = singleExpression()?.unwrapSmartCast() as? FirPropertyAccessExpression ?: return false
        return singleExpr.isSimpleReference() && singleExpr.calleeReference.name.asString() == identifier
    }

    private fun FirBlock.isNullConstant(): Boolean = singleExpression()?.isNullLiteral == true

    private fun FirBlock.singleExpression(): FirExpression? = statements.singleOrNull() as? FirExpression

    private fun FirExpression.unwrapSmartCast(): FirExpression =
        (this as? FirSmartCastExpression)?.originalExpression ?: this

    private fun FirPropertyAccessExpression.isSimpleReference(): Boolean =
        explicitReceiver == null && source?.elementType == KtNodeTypes.REFERENCE_EXPRESSION
}
