package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Redundant maps add complexity to the code and accomplish nothing. They should be removed or replaced with the proper
 * operator.
 *
 * <noncompliant>
 * fun foo(list: List<Int>): List<Int> {
 *     return list
 *         .filter { it > 5 }
 *         .map { it }
 * }
 *
 * fun bar(list: List<Int>): List<Int> {
 *     return list
 *         .filter { it > 5 }
 *         .map {
 *             doSomething(it)
 *             it
 *         }
 * }
 *
 * fun baz(set: Set<Int>): List<Int> {
 *     return set.map { it }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(list: List<Int>): List<Int> {
 *     return list
 *         .filter { it > 5 }
 * }
 *
 * fun bar(list: List<Int>): List<Int> {
 *     return list
 *         .filter { it > 5 }
 *         .onEach {
 *             doSomething(it)
 *         }
 * }
 *
 * fun baz(set: Set<Int>): List<Int> {
 *     return set.toList()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class RedundantHigherOrderMapUsage(config: Config) :
    Rule(
        config,
        "Checks for redundant 'map' calls, which can be removed.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeReference.name.asString() != "map") return
        val symbol = functionCall.calleeSymbol() ?: return
        if (symbol.callableId !in mapCallableIds) return

        val lambda = functionCall.singleNonDestructuringLambda() ?: return
        val body = lambda.body ?: return
        val statements = body.statements
        if (statements.isEmpty()) return

        val receiver = functionCall.dispatchReceiver ?: functionCall.extensionReceiver ?: return
        val receiverType = receiver.resolvedType
        val receiverIsList = receiverType.isSubtypeOf(StandardClassIds.List, session)
        val receiverIsSet = receiverType.isSubtypeOf(StandardClassIds.Set, session)
        val receiverIsSequence = receiverType.isSubtypeOf(StandardClassIds.Sequence, session)
        if (!receiverIsList && !receiverIsSet && !receiverIsSequence) return

        if (!isRedundant(lambda, statements)) return

        val message = when {
            statements.size != 1 -> "This 'map' call can be replaced with 'onEach' or 'forEach'."
            receiverIsSet -> "This 'map' call can be replaced with 'toList'."
            else -> "This 'map' call can be removed."
        }
        val calleeSource = functionCall.calleeReference.source
        if (calleeSource != null) {
            report(calleeSource, message)
        } else {
            report(functionCall, message)
        }
    }

    private fun FirFunctionCall.singleNonDestructuringLambda(): FirAnonymousFunction? {
        val argument = argumentListExpressions().singleOrNull()?.unwrapArgument() ?: return null
        val lambda = (argument as? FirAnonymousFunctionExpression)?.anonymousFunction?.takeIf { it.isLambda }
            ?: return null
        val parameter = lambda.valueParameters.singleOrNull() ?: return null
        if (parameter.name == SpecialNames.DESTRUCT ||
            parameter.source?.elementType == KtNodeTypes.DESTRUCTURING_DECLARATION ||
            leadingDestructuringEntries(lambda.body?.statements.orEmpty()).isNotEmpty()
        ) {
            return null
        }
        return lambda
    }

    private fun isRedundant(lambda: FirAnonymousFunction, statements: List<FirStatement>): Boolean {
        val lambdaParameter = lambda.valueParameters.singleOrNull()?.symbol ?: return false
        val lastStatement = statements.lastOrNull() ?: return false
        if (!isReferenceTo(lastStatement, lambdaParameter)) return false

        val returnsToLambda = mutableListOf<FirReturnExpression>()
        lambda.body?.accept(object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                element.acceptChildren(this)
            }

            override fun visitReturnExpression(returnExpression: FirReturnExpression) {
                if (returnExpression !== lastStatement && returnExpression.target.labeledElement === lambda) {
                    returnsToLambda += returnExpression
                }
                super.visitReturnExpression(returnExpression)
            }
        })
        return returnsToLambda.all { isReferenceTo(it, lambdaParameter) }
    }

    private fun isReferenceTo(statement: FirStatement, symbol: FirValueParameterSymbol): Boolean {
        val expr = when (statement) {
            is FirReturnExpression -> statement.result
            is FirExpression -> statement
            else -> return false
        }.unwrapSmartcastExpression()
        val propertyAccess = expr as? FirPropertyAccessExpression ?: return false
        return propertyAccess.resolvedCallableSymbol() == symbol
    }

    companion object {
        private val mapCallableIds = setOf(
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("map")),
            CallableId(StandardClassIds.BASE_SEQUENCES_PACKAGE, Name.identifier("map")),
        )
    }
}
