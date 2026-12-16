package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isLambdaExpression
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * This rule reports excessive nesting depth in functions. Excessively nested code becomes harder to read and increases
 * its hidden complexity. It might become harder to understand edge-cases of the function.
 *
 * Prefer extracting the nested code into well-named functions to make it easier to understand.
 */
@ActiveByDefault(since = "1.0.0")
class NestedBlockDepth(config: Config) :
    Rule(
        config,
        "Excessive nesting leads to hidden complexity. Prefer extracting code to make it easier to understand.",
    ) {

    @Configuration("The maximum allowed nested block depth for a function")
    private val allowedDepth: Int by config(defaultValue = 4)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind != KtRealSourceElementKind) return
        val visitor = FunctionDepthVisitor(allowedDepth, lightTree)
        namedFunction.accept(visitor)
        if (visitor.isTooDeep) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "Function ${namedFunction.name} is nested too deeply.",
                ),
            )
        }
    }

    private class FunctionDepthVisitor(
        private val allowedDepth: Int,
        private val lightTree: LightTreeContext?,
    ) : FirVisitorVoid() {

        var depth: Int = 0
        var maxDepth: Int = 0
        var isTooDeep: Boolean = false

        private fun inc() {
            depth++
            if (depth > allowedDepth) {
                isTooDeep = true
                if (depth > maxDepth) maxDepth = depth
            }
        }

        private fun dec() {
            depth--
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitWhenExpression(whenExpression: FirWhenExpression) {
            if (whenExpression.isIfExpression) {
                visitIfChain(whenExpression, isElseIf = false)
            } else {
                inc()
                whenExpression.acceptChildren(this)
                dec()
            }
        }

        private fun visitIfChain(ifExpression: FirWhenExpression, isElseIf: Boolean) {
            if (!isElseIf) inc()
            for (branch in ifExpression.branches) {
                val condition = branch.condition
                if (condition is FirElseIfTrueCondition) {
                    val isExplicitBlock = branch.result.source?.elementType == KtNodeTypes.BLOCK
                    val nestedIf = if (!isExplicitBlock) {
                        branch.result.statements.singleOrNull() as? FirWhenExpression
                    } else {
                        null
                    }
                    if (nestedIf != null && nestedIf.isIfExpression) {
                        // else-if does not add an extra nesting level
                        visitIfChain(nestedIf, isElseIf = true)
                    } else {
                        branch.result.accept(this)
                    }
                } else {
                    condition.accept(this)
                    branch.result.accept(this)
                }
            }
            if (!isElseIf) dec()
        }

        override fun visitWhileLoop(whileLoop: FirWhileLoop) {
            inc()
            whileLoop.acceptChildren(this)
            dec()
        }

        override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
            inc()
            doWhileLoop.acceptChildren(this)
            dec()
        }

        override fun visitTryExpression(tryExpression: FirTryExpression) {
            inc()
            tryExpression.acceptChildren(this)
            dec()
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            if (functionCall.calleeReference.name.asString() in NESTING_FUNCTIONS) {
                val hasTrailingLambda = hasTrailingLambdaBody(functionCall)
                if (hasTrailingLambda) inc()
                functionCall.acceptChildren(this)
                if (hasTrailingLambda) dec()
            }
        }

        private fun hasTrailingLambdaBody(call: FirFunctionCall): Boolean {
            val lambdas = call.argumentListExpressions()
                .filterIsInstance<FirAnonymousFunctionExpression>()
                .filter { it.isLambdaExpression && it.anonymousFunction.body != null }
            if (lambdas.isEmpty()) return false
            val tree = lightTree ?: return true
            return lambdas.any { lambda ->
                var node = lambda.source?.lighterASTNode ?: return@any true
                var found = false
                repeat(3) {
                    val parent = tree.parent(node) ?: return@repeat
                    if (parent.tokenType == KtNodeTypes.LAMBDA_ARGUMENT) {
                        found = true
                        return@repeat
                    }
                    node = parent
                }
                found
            }
        }
    }

    companion object {
        private val NESTING_FUNCTIONS = setOf("run", "let", "apply", "with", "use", "forEach")
    }
}
