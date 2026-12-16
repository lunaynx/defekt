package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isMarkedNullable
import dev.defekt.fir.utils.isSubtypeOf
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.references.toResolvedVariableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirVariableSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Turn on this rule to flag usage of `any` which can either be replaced with simple `contains` call
 * or can removed entirely to reduce visual complexity.
 *
 * <noncompliant>
 * val a = 1
 * list.any { it == a }
 * </noncompliant>
 *
 * <compliant>
 * val a = 1
 * list.contains(a)
 * </compliant>
 */
class UnnecessaryAny(config: Config) :
    Rule(
        config,
        "The `any {  }` usage is unnecessary.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeSymbol()?.callableId != anyCallableId) return

        val msg = shouldBeReported(functionCall) ?: return
        val callNode = callNodeOf(functionCall)
        if (callNode != null) {
            report(callNode, msg)
        } else {
            report(functionCall, msg)
        }
    }

    private fun shouldBeReported(call: FirFunctionCall): String? {
        val argument = call.argumentListExpressions().singleOrNull()?.unwrapArgument() ?: return null
        val anonFunc = (argument as? FirAnonymousFunctionExpression)?.anonymousFunction ?: return null
        val body = anonFunc.body ?: return null
        val param = anonFunc.valueParameters.singleOrNull() ?: return null

        val destructuredProps = leadingDestructuringEntries(body.statements)
        val actualStatements = body.statements
            .drop(destructuredProps.size)
            .filterNot { it.isSyntheticUnitReturn() }
        if (actualStatements.isEmpty()) return null

        val isDestructuring = destructuredProps.isNotEmpty() ||
            param.name == SpecialNames.DESTRUCT ||
            param.source?.elementType == KtNodeTypes.DESTRUCTURING_DECLARATION
        if (isDestructuring) {
            val entrySymbols: Set<FirVariableSymbol<*>> = destructuredProps.map { it.symbol }.toSet()
            return if (actualStatements.sumOf { it.countVariableReferences(entrySymbols) } == 0) {
                ANY_CAN_BE_OMITTED_MSG
            } else {
                null
            }
        }

        val paramSymbol = param.symbol
        if (actualStatements.sumOf { it.countVariableReferences(setOf(paramSymbol)) } == 0) {
            return ANY_CAN_BE_OMITTED_MSG
        }

        if (actualStatements.size != 1) return null

        val singleStatement = actualStatements.single()
        val expression = when (singleStatement) {
            is FirReturnExpression -> singleStatement.result
            is FirExpression -> singleStatement
            else -> return null
        }.unwrapSmartcastExpression()

        return when {
            expression is FirEqualityOperatorCall && expression.operation == FirOperation.EQ -> {
                val args = expression.arguments
                if (args.size != 2) return null
                isUsageOfValueAndItEligible(paramSymbol, args[0], args[1])
            }

            expression is FirFunctionCall && expression.isCallingEquals() -> {
                val receiver = expression.explicitReceiver ?: expression.dispatchReceiver ?: expression.extensionReceiver
                val arg = expression.argumentListExpressions().singleOrNull()?.unwrapArgument()
                isUsageOfValueAndItEligible(paramSymbol, receiver, arg)
            }

            else -> null
        }
    }

    private fun isUsageOfValueAndItEligible(
        paramSymbol: FirValueParameterSymbol,
        leftExpression: FirExpression?,
        rightExpression: FirExpression?,
    ): String? {
        if (leftExpression == null || rightExpression == null) return null

        val targetSymbols: Set<FirVariableSymbol<*>> = setOf(paramSymbol)
        val itRefCountInLeft = leftExpression.countVariableReferences(targetSymbols)
        val itRefCountInRight = rightExpression.countVariableReferences(targetSymbols)

        return when {
            itRefCountInLeft > 0 && itRefCountInRight > 0 -> null

            itRefCountInLeft == 0 && itRefCountInRight == 0 -> ANY_CAN_BE_OMITTED_MSG

            itRefCountInRight == 1 && itRefCountInLeft == 0 ->
                isUsageOfValueAndItEligible(paramSymbol, rightExpression, leftExpression)

            itRefCountInLeft == 1 && itRefCountInRight == 0 -> {
                val leftAccess = leftExpression.unwrapSmartcastExpression() as? FirPropertyAccessExpression
                    ?: return null
                if (leftAccess.calleeReference.toResolvedVariableSymbol() != paramSymbol) return null
                val itType = paramSymbol.resolvedReturnType
                val valueType = rightExpression.resolvedType
                if (valueType.isSubtypeOf(itType, session)) {
                    USE_CONTAINS_MSG
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun FirFunctionCall.isCallingEquals(): Boolean {
        val symbol = calleeSymbol() as? FirNamedFunctionSymbol ?: return false
        return symbol.name.asString() == "equals" &&
            symbol.resolvedReturnType.classId == StandardClassIds.Boolean &&
            symbol.valueParameterSymbols.singleOrNull()?.resolvedReturnType?.let {
                it.classId == StandardClassIds.Any && it.isMarkedNullable
            } == true
    }

    private fun FirElement.countVariableReferences(targets: Set<FirVariableSymbol<*>>): Int {
        if (targets.isEmpty()) return 0
        var count = 0
        accept(object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                element.acceptChildren(this)
            }

            override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                val resolved = propertyAccessExpression.calleeReference.toResolvedVariableSymbol()
                if (resolved != null && resolved in targets) {
                    count++
                }
                super.visitPropertyAccessExpression(propertyAccessExpression)
            }
        })
        return count
    }

    private fun FirStatement.isSyntheticUnitReturn(): Boolean =
        this is FirReturnExpression &&
            (
                source?.kind is KtFakeSourceElementKind.ImplicitUnit ||
                    result.source?.kind is KtFakeSourceElementKind.ImplicitUnit
                )

    private fun callNodeOf(call: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = call.source?.lighterASTNode ?: return null
        if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            return tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
        }
        return node
    }

    companion object {
        private val anyCallableId = CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("any"))
        private const val USE_CONTAINS_MSG =
            "Use `contains` instead of `any {  }` call to check the presence of the element"
        private const val ANY_CAN_BE_OMITTED_MSG = "`any {  }` expression can be omitted"
    }
}
