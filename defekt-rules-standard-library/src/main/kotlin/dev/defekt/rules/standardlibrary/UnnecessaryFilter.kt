package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.fir.references.toResolvedVariableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Unnecessary filters add complexity to the code and accomplish nothing. They should be removed.
 *
 * <noncompliant>
 * val x = listOf(1, 2, 3)
 *      .filter { it > 1 }
 *      .count()
 *
 * val x = listOf(1, 2, 3)
 *      .filter { it > 1 }
 *      .isEmpty()
 * </noncompliant>
 *
 * <compliant>
 * val x = listOf(1, 2, 3)
 *      .count { it > 2 }
 *
 * val x = listOf(1, 2, 3)
 *      .none { it > 1 }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UnnecessaryFilter(config: Config) :
    Rule(
        config,
        "`filter()` with other collection operations may be simplified.",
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
        checkFilterCall(functionCall)
        super.visitFunctionCall(functionCall)
    }

    private fun checkFilterCall(functionCall: FirFunctionCall) {
        val calleeFqName = functionCall.calleeSymbol()?.fqName() ?: return
        if (calleeFqName !in filterFqNames) return

        val argument = functionCall.argumentListExpressions().singleOrNull()?.unwrapArgument() ?: return
        val lambdaExpr = (argument as? FirAnonymousFunctionExpression)?.takeIf { it.anonymousFunction.isLambda }
            ?: return
        val tree = lightTree ?: return
        val lambdaNode = lambdaExpr.source?.lighterASTNode ?: return
        val lambdaArgumentText = tree.textOf(lambdaNode)

        val nextCall = findNextAccess(functionCall) ?: return
        if (nextCall is FirFunctionCall && nextCall.argumentListExpressions().isNotEmpty()) return

        val nextFqName = nextCall.resolvedCallableSymbol()?.fqName() ?: return
        val secondCall = secondCalls[nextFqName] ?: return

        val callNode = callNodeOf(functionCall)
        val callText = if (callNode != null) tree.textOf(callNode) else functionCall.calleeReference.name.asString()
        val message = "'$callText' can be replaced by '${secondCall.correctOperator} $lambdaArgumentText'"
        if (callNode != null) {
            report(callNode, message)
        } else {
            report(functionCall, message)
        }
    }

    private fun findNextAccess(filterCall: FirFunctionCall): FirQualifiedAccessExpression? {
        var child: FirElement = filterCall
        var parentIdx = parentStack.lastIndex
        while (parentIdx >= 0 && parentStack[parentIdx] is FirSmartCastExpression) {
            child = parentStack[parentIdx]
            parentIdx--
        }
        if (parentIdx < 0) return null

        val parent = parentStack[parentIdx]
        if (parent is FirQualifiedAccessExpression && parent.hasDirectReceiver(child)) {
            return parent
        }
        if (parent is FirSafeCallExpression && parent.receiver === child) {
            return parent.selector as? FirQualifiedAccessExpression
        }
        if (parent is FirProperty && parent.initializer === child) {
            val block = parentStack.getOrNull(parentIdx - 1) as? FirBlock ?: return null
            return findSingleNextAccessViaProperty(parent, block)
        }
        return null
    }

    private fun findSingleNextAccessViaProperty(
        property: FirProperty,
        block: FirBlock,
    ): FirQualifiedAccessExpression? {
        val propertyIndex = block.statements.indexOf(property)
        if (propertyIndex < 0) return null

        val matches = collectPropertyReferences(property.symbol, block.statements.drop(propertyIndex + 1))
        val (reference, ancestors) = matches.singleOrNull() ?: return null

        var child: FirElement = reference
        var idx = ancestors.lastIndex
        while (idx >= 0 && ancestors[idx] is FirSmartCastExpression) {
            child = ancestors[idx]
            idx--
        }
        if (idx < 0) return null

        val qualifiedContainer = ancestors[idx]
        val selectorAccess: FirQualifiedAccessExpression = when {
            qualifiedContainer is FirQualifiedAccessExpression && qualifiedContainer.hasDirectReceiver(child) ->
                qualifiedContainer

            qualifiedContainer is FirSafeCallExpression && qualifiedContainer.receiver === child ->
                qualifiedContainer.selector as? FirQualifiedAccessExpression ?: return null

            else -> return null
        }

        var enclosingChild: FirElement = qualifiedContainer
        var outerIdx = idx - 1
        while (outerIdx >= 0 && ancestors[outerIdx] is FirSmartCastExpression) {
            enclosingChild = ancestors[outerIdx]
            outerIdx--
        }
        val enclosing = ancestors.getOrNull(outerIdx) ?: return null
        val isUsedAsPropertyOrReturn =
            (enclosing is FirProperty && enclosing.initializer === enclosingChild) ||
                (enclosing is FirReturnExpression && enclosing.result === enclosingChild)

        return if (isUsedAsPropertyOrReturn) selectorAccess else null
    }

    private fun collectPropertyReferences(
        targetSymbol: FirPropertySymbol,
        statements: List<FirElement>,
    ): List<Pair<FirPropertyAccessExpression, List<FirElement>>> {
        val results = mutableListOf<Pair<FirPropertyAccessExpression, List<FirElement>>>()
        val stack = ArrayDeque<FirElement>()
        val visitor = object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                stack.addLast(element)
                try {
                    element.acceptChildren(this)
                } finally {
                    val _ = stack.removeLast()
                }
            }

            override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                if (propertyAccessExpression.calleeReference.toResolvedVariableSymbol() == targetSymbol) {
                    results += propertyAccessExpression to stack.toList()
                }
                super.visitPropertyAccessExpression(propertyAccessExpression)
            }
        }
        statements.forEach { it.accept(visitor) }
        return results
    }

    private fun FirQualifiedAccessExpression.hasDirectReceiver(candidate: FirElement): Boolean =
        explicitReceiver === candidate || dispatchReceiver === candidate || extensionReceiver === candidate

    private fun callNodeOf(call: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = call.source?.lighterASTNode ?: return null
        if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            return tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
        }
        return node
    }

    private data class SecondCall(val fqName: String, val correctOperator: String = fqName.substringAfterLast('.'))

    companion object {
        private val filterFqNames = setOf(
            "kotlin.collections.filter",
            "kotlin.sequences.filter",
            "kotlin.text.filter",
        )

        private val secondCalls = listOf(
            SecondCall("kotlin.collections.List.size", "count"),
            SecondCall("kotlin.collections.Collection.size", "count"),
            SecondCall("kotlin.collections.List.isEmpty", "none"),
            SecondCall("kotlin.collections.Collection.isEmpty", "none"),
            SecondCall("kotlin.collections.isNotEmpty", "any"),
            SecondCall("kotlin.collections.count"),
            SecondCall("kotlin.collections.any"),
            SecondCall("kotlin.collections.none"),
            SecondCall("kotlin.collections.first"),
            SecondCall("kotlin.collections.firstOrNull"),
            SecondCall("kotlin.collections.last"),
            SecondCall("kotlin.collections.lastOrNull"),
            SecondCall("kotlin.collections.single"),
            SecondCall("kotlin.collections.singleOrNull"),
            SecondCall("kotlin.sequences.count"),
            SecondCall("kotlin.sequences.any"),
            SecondCall("kotlin.sequences.none"),
            SecondCall("kotlin.sequences.first"),
            SecondCall("kotlin.sequences.firstOrNull"),
            SecondCall("kotlin.sequences.last"),
            SecondCall("kotlin.sequences.lastOrNull"),
            SecondCall("kotlin.sequences.single"),
            SecondCall("kotlin.sequences.singleOrNull"),
            SecondCall("kotlin.text.isEmpty", "none"),
            SecondCall("kotlin.text.isNotEmpty", "any"),
            SecondCall("kotlin.text.count"),
            SecondCall("kotlin.text.any"),
            SecondCall("kotlin.text.none"),
            SecondCall("kotlin.text.first"),
            SecondCall("kotlin.text.firstOrNull"),
            SecondCall("kotlin.text.last"),
            SecondCall("kotlin.text.lastOrNull"),
            SecondCall("kotlin.text.single"),
            SecondCall("kotlin.text.singleOrNull"),
        ).associateBy { it.fqName }
    }
}
