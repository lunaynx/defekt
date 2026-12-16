package dev.defekt.rules.performance

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports cast of unnecessary type casting. Cases like this can be
 * replaced with type checking for performance reasons.
 *
 * <noncompliant>
 * fun foo() {
 *     val objList: List<Any> = emptyList()
 *     objList.any { it as? String != null }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     val objList: List<Any> = emptyList()
 *     objList.any { it is String }
 * }
 * </compliant>
 */
class UnnecessaryTypeCasting(config: Config) :
    Rule(
        config,
        "Unnecessary type casting is found. Consider using type checking.",
    ) {

    override fun visitEqualityOperatorCall(equalityOperatorCall: FirEqualityOperatorCall) {
        super.visitEqualityOperatorCall(equalityOperatorCall)

        if (equalityOperatorCall.operation != FirOperation.NOT_EQ) return
        val args = equalityOperatorCall.arguments
        if (args.size != 2) return

        val safeCast = when {
            args[0].isNullLiteral -> args[1] as? FirTypeOperatorCall
            args[1].isNullLiteral -> args[0] as? FirTypeOperatorCall
            else -> null
        } ?: return

        if (safeCast.operation != FirOperation.SAFE_AS) return

        val operatorNode = safeCast.source?.lighterASTNode?.let { node ->
            lightTree?.firstChildOfType(node, KtTokens.AS_SAFE)
        }
        val entity = if (operatorNode != null) {
            Entity.from(operatorNode, fileContext)
        } else {
            Entity.from(safeCast, fileContext)
        }
        val message = "Unnecessary type casting, which can cause perf issues. Use type checking instead."
        report(Finding(entity, message))
    }
}
