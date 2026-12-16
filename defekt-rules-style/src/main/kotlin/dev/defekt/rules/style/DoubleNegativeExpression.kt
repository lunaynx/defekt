package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Detects expressions with two or more calls of operator `not` could be simplified.
 *
 * <noncompliant>
 * isValid.not().not()
 * !isValid.not()
 * !!isValid
 * </noncompliant>
 *
 * <compliant>
 * isValid
 * </compliant>
 */
class DoubleNegativeExpression(config: Config) :
    Rule(
        config,
        "Expression with two or more calls of operator `not` could be simplified.",
    ) {

    private val visitedNotCalls: MutableSet<FirFunctionCall> =
        Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        visitedNotCalls.clear()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall !in visitedNotCalls && functionCall.isBooleanNotCall()) {
            var count = 0
            var current: FirExpression? = functionCall
            while (current is FirFunctionCall && current.isBooleanNotCall()) {
                val _ = visitedNotCalls.add(current)
                count++
                current = current.explicitReceiver ?: current.dispatchReceiver
            }
            if (count >= 2) {
                report(
                    Finding(
                        Entity.from(functionCall, fileContext),
                        "Expression with two or more calls of operator `not` could be simplified.",
                    ),
                )
            }
        }
        super.visitFunctionCall(functionCall)
    }

    private fun FirFunctionCall.isBooleanNotCall(): Boolean =
        source?.kind is KtRealSourceElementKind && calleeSymbol()?.callableId == booleanNotCallableId

    companion object {
        private val booleanNotCallableId = CallableId(StandardClassIds.Boolean, Name.identifier("not"))
    }
}
