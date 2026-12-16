package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirArgumentList
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * `apply` expressions are used frequently, but sometimes their usage should be replaced with
 * an ordinary method/extension function call to reduce visual complexity
 *
 * <noncompliant>
 * config.apply { version = "1.2" } // can be replaced with `config.version = "1.2"`
 * config?.apply { environment = "test" } // can be replaced with `config?.environment = "test"`
 * config?.apply { println(version) } // `apply` can be replaced by `let`
 * </noncompliant>
 *
 * <compliant>
 * config.apply {
 *     version = "1.2"
 *     environment = "test"
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class UnnecessaryApply(config: Config) :
    Rule(
        config,
        "The `apply` usage is unnecessary and can be removed.",
    ) {

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun postVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        try {
            element.acceptChildren(this)
        } finally {
            val _ = parentStack.removeLast()
        }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        checkApplyCall(functionCall)
        super.visitFunctionCall(functionCall)
    }

    private fun checkApplyCall(functionCall: FirFunctionCall) {
        if (functionCall.calleeReference.name.asString() != "apply") return
        if (functionCall.calleeSymbol()?.callableId != applyCallableId) return

        val lambdaExpr = functionCall.argumentListExpressions().singleOrNull()
            ?.unwrapArgument() as? FirAnonymousFunctionExpression ?: return
        if (!lambdaExpr.isTrailingLambda || !lambdaExpr.anonymousFunction.isLambda) return

        if (!hasOnlyOneMemberAccessStatement(lambdaExpr.anonymousFunction)) return
        if (isExpressionValueUsed(functionCall, parentStack)) return

        val parent = parentStack.lastOrNull()
        val isSafeCall = parent is FirSafeCallExpression && parent.selector === functionCall
        val message = if (isSafeCall) {
            "apply can be replaced with let or an if"
        } else {
            "apply expression can be omitted"
        }

        val callNode = callNodeOf(functionCall)
        if (callNode != null) {
            report(callNode, message)
        } else {
            report(functionCall, message)
        }
    }

    private fun hasOnlyOneMemberAccessStatement(lambda: FirAnonymousFunction): Boolean {
        val receiverParamSymbol = lambda.receiverParameter?.symbol ?: return false
        val body = lambda.body ?: return false
        val statements = body.statements
            .filterNot { it.isSyntheticUnitReturn() }
            .map { statement ->
                if (statement is FirReturnExpression && statement.source?.kind is KtFakeSourceElementKind.ImplicitReturn) {
                    statement.result
                } else {
                    statement
                }
            }
        val singleStatement = statements.singleOrNull() ?: return false
        val unwrapped: FirStatement = if (singleStatement is FirExpression) {
            singleStatement.unwrapSmartcastExpression()
        } else {
            singleStatement
        }

        val targetElement: FirElement = when (unwrapped) {
            // for an assignment expression only consider whether members on the LHS use the apply{} context
            is FirVariableAssignment -> unwrapped.lValue

            is FirThisReceiverExpression, is FirPropertyAccessExpression -> unwrapped

            is FirFunctionCall -> {
                if (unwrapped.origin == FirFunctionCallOrigin.Operator &&
                    unwrapped.source?.elementType == KtNodeTypes.BINARY_EXPRESSION
                ) {
                    return false
                }
                unwrapped
            }

            else -> return false
        }

        val receiverReferences = mutableSetOf<FirThisReceiverExpression>()
        targetElement.accept(object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                element.acceptChildren(this)
            }

            override fun visitThisReceiverExpression(thisReceiverExpression: FirThisReceiverExpression) {
                if (thisReceiverExpression.calleeReference.boundSymbol == receiverParamSymbol) {
                    receiverReferences += thisReceiverExpression
                }
                super.visitThisReceiverExpression(thisReceiverExpression)
            }
        })
        return receiverReferences.size == 1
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
        private val applyCallableId = CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("apply"))
    }
}

internal fun isExpressionValueUsed(expression: FirExpression, parents: List<FirElement>): Boolean {
    var current: FirElement = expression
    for (index in parents.lastIndex downTo 0) {
        val parent = parents[index]
        when (parent) {
            is FirSafeCallExpression -> {
                if (parent.selector === current) {
                    current = parent
                } else {
                    return true
                }
            }

            is FirSmartCastExpression, is FirWrappedArgumentExpression -> {
                current = parent
            }

            is FirBlock -> {
                if (parent.statements.lastOrNull() !== current) return false
                current = parent
            }

            is FirWhenBranch -> {
                if (parent.condition === current) return true
                if (parent.result === current) {
                    current = parent
                } else {
                    return false
                }
            }

            is FirWhenExpression -> {
                if (parent.subjectVariable?.initializer === current) return true
                current = parent
            }

            is FirCatch -> {
                current = parent
            }

            is FirTryExpression -> {
                if (parent.finallyBlock === current) return false
                current = parent
            }

            is FirReturnExpression -> return parent.result === current

            is FirLoop -> return parent.condition === current

            is FirVariable, is FirVariableAssignment, is FirArgumentList, is FirExpression -> return true

            else -> return false
        }
    }
    return false
}
