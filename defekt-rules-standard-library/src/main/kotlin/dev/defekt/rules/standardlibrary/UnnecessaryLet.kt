package dev.defekt.rules.standardlibrary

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
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.references.toResolvedVariableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirVariableSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * `let` expressions are used extensively in our code for null-checking and chaining functions,
 * but sometimes their usage should be replaced with an ordinary method/extension function call
 * to reduce visual complexity.
 *
 * <noncompliant>
 * a.let { print(it) } // can be replaced with `print(a)`
 * a.let { it.plus(1) } // can be replaced with `a.plus(1)`
 * a?.let { it.plus(1) } // can be replaced with `a?.plus(1)`
 * a?.let { that -> that.plus(1) }?.let { it.plus(1) } // can be replaced with `a?.plus(1)?.plus(1)`
 * a.let { 1.plus(1) } // can be replaced with `1.plus(1)`
 * a?.let { 1.plus(1) } // can be replaced with `if (a != null) 1.plus(1)`
 * </noncompliant>
 *
 * <compliant>
 * a?.let { print(it) }
 * a?.let { 1.plus(it) } ?.let { msg -> print(msg) }
 * a?.let { it.plus(it) }
 * val b = a?.let { 1.plus(1) }
 * </compliant>
 */
class UnnecessaryLet(config: Config) :
    Rule(
        config,
        "The `let` usage is unnecessary.",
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
        checkLetCall(functionCall)
        super.visitFunctionCall(functionCall)
    }

    private fun checkLetCall(functionCall: FirFunctionCall) {
        if (functionCall.calleeReference.name.asString() != "let") return
        if (functionCall.calleeSymbol()?.callableId != letCallableId) return

        val lambdaExpr = (functionCall.argumentListExpressions().singleOrNull()?.unwrapArgument() as? FirAnonymousFunctionExpression)
            ?.takeIf { it.isTrailingLambda && it.anonymousFunction.isLambda }
        val lambda = lambdaExpr?.anonymousFunction

        val parent = parentStack.lastOrNull()
        val isSafeCall = parent is FirSafeCallExpression && parent.selector === functionCall

        val referenceCount = lambda?.let { countLambdaParameterReferences(it, functionCall, parent) } ?: 0
        if (referenceCount > 1) return

        if (isSafeCall) {
            if (lambda != null) {
                when {
                    referenceCount == 0 && !isExpressionValueUsed(functionCall, parentStack) ->
                        reportLetCall(functionCall, "let expression can be replaced with a simple if")

                    referenceCount == 1 && canBeReplacedWithCall(lambda) ->
                        reportLetCall(functionCall, "let expression can be omitted")
                }
            }
        } else {
            if (referenceCount == 0 || (lambda != null && canBeReplacedWithCall(lambda)) || !inCallChains(functionCall)) {
                reportLetCall(functionCall, "let expression can be omitted")
            }
        }
    }

    private fun reportLetCall(call: FirFunctionCall, message: String) {
        val callNode = callNodeOf(call)
        if (callNode != null) {
            report(callNode, message)
        } else {
            report(call, message)
        }
    }

    private fun inCallChains(letCall: FirFunctionCall): Boolean {
        if (letCall.explicitReceiver == null || letCall.source?.elementType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            return false
        }

        val receiver = letCall.explicitReceiver?.unwrapSmartcastExpression()
        val hasQualifiedReceiver = receiver is FirSafeCallExpression ||
            (
                receiver is FirQualifiedAccessExpression &&
                    receiver.explicitReceiver != null &&
                    receiver.source?.elementType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION
                )
        if (hasQualifiedReceiver) return true

        var child: FirElement = letCall
        var idx = parentStack.lastIndex
        while (idx >= 0 && parentStack[idx] is FirSmartCastExpression) {
            child = parentStack[idx]
            idx--
        }
        val parent = parentStack.getOrNull(idx) ?: return false
        return (parent is FirSafeCallExpression && parent.receiver === child) ||
            (
                parent is FirQualifiedAccessExpression &&
                    parent.explicitReceiver === child &&
                    parent.source?.elementType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION
                )
    }

    private fun canBeReplacedWithCall(lambda: FirAnonymousFunction): Boolean {
        val body = lambda.body ?: return false
        val param = lambda.valueParameters.singleOrNull()
        val destructuredProps = leadingDestructuringEntries(body.statements)
        val realStatements = body.statements
            .drop(destructuredProps.size)
            .filterNot { it.isSyntheticUnitReturn() }
            .map { statement ->
                if (statement is FirReturnExpression && statement.source?.kind is KtFakeSourceElementKind.ImplicitReturn) {
                    statement.result
                } else {
                    statement
                }
            }

        val rawSingle = realStatements.singleOrNull() as? FirExpression ?: return false
        val singleExpression = if (
            rawSingle is FirBlock && rawSingle.source?.kind is KtFakeSourceElementKind.LambdaDestructuringBlock
        ) {
            rawSingle.statements.singleOrNull() as? FirExpression ?: return false
        } else {
            rawSingle
        }
        val root = rootOfQualifiedChain(singleExpression) as? FirPropertyAccessExpression ?: return false
        val rootSymbol = root.calleeReference.toResolvedVariableSymbol() ?: return false

        val lambdaParamSymbols: Set<FirVariableSymbol<*>> = buildSet {
            destructuredProps.forEach { this += it.symbol }
            if (param != null) this += param.symbol
        }
        return rootSymbol in lambdaParamSymbols
    }

    private fun rootOfQualifiedChain(expression: FirExpression): FirExpression? {
        var current = expression.unwrapSmartcastExpression()
        var stepped = false
        while (true) {
            val next = when (current) {
                is FirSafeCallExpression -> current.receiver

                is FirQualifiedAccessExpression -> {
                    val explicit = current.explicitReceiver
                    if (explicit != null && current.source?.elementType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
                        explicit
                    } else {
                        null
                    }
                }

                else -> null
            } ?: break
            stepped = true
            current = next.unwrapSmartcastExpression()
        }
        return if (stepped) current else null
    }

    private fun countLambdaParameterReferences(
        lambda: FirAnonymousFunction,
        letCall: FirFunctionCall,
        parent: FirElement?,
    ): Int {
        val body = lambda.body ?: return 0
        val param = lambda.valueParameters.singleOrNull()
        val destructuredProps = leadingDestructuringEntries(body.statements)
        val actualStatements = body.statements.drop(destructuredProps.size)

        val isDestructuring = param != null && (
            destructuredProps.isNotEmpty() ||
                param.name == SpecialNames.DESTRUCT ||
                param.source?.elementType == KtNodeTypes.DESTRUCTURING_DECLARATION
            )

        val targetSymbols = mutableSetOf<FirVariableSymbol<*>>()
        if (isDestructuring) {
            destructuredProps.forEach { targetSymbols += it.symbol }
        } else if (param != null) {
            targetSymbols += param.symbol
        }

        val rawReceiver = if (parent is FirSafeCallExpression && parent.selector === letCall) {
            parent.receiver
        } else {
            letCall.explicitReceiver
        }?.unwrapSmartcastExpression()
        val receiverSymbol = (rawReceiver as? FirPropertyAccessExpression)?.calleeReference?.toResolvedVariableSymbol()
        if (receiverSymbol != null) {
            targetSymbols += receiverSymbol
        }

        if (targetSymbols.isEmpty()) return 0

        var count = 0
        val visitor = object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                element.acceptChildren(this)
            }

            override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                val resolved = propertyAccessExpression.calleeReference.toResolvedVariableSymbol()
                if (resolved != null && resolved in targetSymbols) {
                    count++
                }
                super.visitPropertyAccessExpression(propertyAccessExpression)
            }
        }
        actualStatements.forEach { it.accept(visitor) }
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
        private val letCallableId = CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("let"))
    }
}

internal fun leadingDestructuringEntries(statements: List<FirStatement>): List<FirProperty> =
    statements
        .takeWhile { it is FirProperty && it.source?.elementType == KtNodeTypes.DESTRUCTURING_DECLARATION_ENTRY }
        .filterIsInstance<FirProperty>()
