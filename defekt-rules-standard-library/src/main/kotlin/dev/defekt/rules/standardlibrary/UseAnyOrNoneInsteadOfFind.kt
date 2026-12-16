package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Turn on this rule to flag `find` calls for null check that can be replaced with a `any` or `none` call.
 *
 * <noncompliant>
 * listOf(1, 2, 3).find { it == 4 } != null
 * listOf(1, 2, 3).find { it == 4 } == null
 * </noncompliant>
 *
 * <compliant>
 * listOf(1, 2, 3).any { it == 4 }
 * listOf(1, 2, 3).none { it == 4 }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseAnyOrNoneInsteadOfFind(config: Config) :
    Rule(
        config,
        "Use `any` or `none` instead of `find` and `null` checks.",
    ) {

    override fun visitEqualityOperatorCall(equalityOperatorCall: FirEqualityOperatorCall) {
        super.visitEqualityOperatorCall(equalityOperatorCall)

        val replacement = when (equalityOperatorCall.operation) {
            FirOperation.NOT_EQ, FirOperation.NOT_IDENTITY -> "any"
            FirOperation.EQ, FirOperation.IDENTITY -> "none"
            else -> return
        }

        val args = equalityOperatorCall.arguments
        if (args.size != 2) return

        val left = args[0].unwrapSmartcastExpression()
        val right = args[1].unwrapSmartcastExpression()
        val call = when {
            left.isNullLiteral -> right as? FirFunctionCall
            right.isNullLiteral -> left as? FirFunctionCall
            else -> null
        } ?: return

        val calleeId = call.calleeSymbol()?.callableId ?: return
        if (calleeId !in functionIds) return

        val functionName = call.calleeReference.name.asString()
        val message = "Use '$replacement' instead of '$functionName'"
        val callNode = callNodeOf(call)
        if (callNode != null) {
            report(callNode, message)
        } else {
            report(call, message)
        }
    }

    private fun callNodeOf(call: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = call.source?.lighterASTNode ?: return null
        if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            return tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
        }
        return node
    }

    companion object {
        private val functionNames = listOf("find", "firstOrNull", "lastOrNull")
        private val functionIds = listOf(
            StandardClassIds.BASE_COLLECTIONS_PACKAGE,
            StandardClassIds.BASE_SEQUENCES_PACKAGE,
            StandardClassIds.BASE_TEXT_PACKAGE,
        ).flatMap { pkg ->
            functionNames.map { CallableId(pkg, Name.identifier(it)) }
        }.toSet()
    }
}
