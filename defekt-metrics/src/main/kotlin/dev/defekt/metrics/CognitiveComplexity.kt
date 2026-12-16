package dev.defekt.metrics

import dev.defekt.api.LightTreeContext
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isLambdaExpression
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.contracts.description.LogicOperationKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirBreakExpression
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirContinueExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirJump
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.util.getChildren
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Kotlin FIR implementation of the cognitive complexity metric.
 *
 * Based on "Cognitive Complexity: A new way of measuring understandability" by G. Ann Campbell (SonarSource).
 */
class CognitiveComplexity private constructor(
    private val lightTree: LightTreeContext?,
) : FirVisitorVoid() {

    private var complexity: Int = 0
    private var insideObjectLiteralDepth: Int = 0

    override fun visitElement(element: FirElement) {
        element.acceptChildren(this)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        insideObjectLiteralDepth++
        anonymousObject.acceptChildren(this)
        insideObjectLiteralDepth--
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (insideObjectLiteralDepth > 0) return
        val visitor = FunctionComplexity(namedFunction, lightTree)
        visitor.visitNamedFunction(namedFunction)
        complexity += visitor.complexity
    }

    private data class BooleanOpEntry(
        val op: LogicOperationKind,
        val isEnclosed: Boolean,
    )

    private class FunctionComplexity(
        private val givenFunction: FirNamedFunction,
        private val lightTree: LightTreeContext?,
    ) : FirVisitorVoid() {
        var complexity: Int = 0
            private set

        private var nesting: Int = 0
        private var insideObjectLiteralDepth: Int = 0
        private val visitedBooleanOps: MutableSet<FirBooleanOperatorExpression> =
            Collections.newSetFromMap(IdentityHashMap())

        private fun addComplexity() {
            complexity += 1 + nesting
        }

        private inline fun nestAround(block: () -> Unit) {
            nesting++
            block()
            nesting--
        }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
            insideObjectLiteralDepth++
            anonymousObject.acceptChildren(this)
            insideObjectLiteralDepth--
        }

        override fun visitNamedFunction(namedFunction: FirNamedFunction) {
            when {
                namedFunction === givenFunction -> namedFunction.acceptChildren(this)
                insideObjectLiteralDepth == 0 -> nestAround { namedFunction.acceptChildren(this) }
            }
        }

        override fun visitAnonymousFunctionExpression(anonymousFunctionExpression: FirAnonymousFunctionExpression) {
            if (anonymousFunctionExpression.isLambdaExpression) {
                nestAround { anonymousFunctionExpression.acceptChildren(this) }
            } else {
                anonymousFunctionExpression.acceptChildren(this)
            }
        }

        override fun visitWhenExpression(whenExpression: FirWhenExpression) {
            if (whenExpression.isIfExpression) {
                visitIfChain(whenExpression, isElseIf = false)
            } else {
                addComplexity()
                nestAround { whenExpression.acceptChildren(this) }
            }
        }

        private fun visitIfChain(ifExpression: FirWhenExpression, isElseIf: Boolean) {
            val branches = ifExpression.branches
            for ((index, branch) in branches.withIndex()) {
                val condition = branch.condition
                if (condition is FirElseIfTrueCondition) {
                    val isExplicitBlock = branch.result.source?.elementType == KtNodeTypes.BLOCK
                    val nestedIf = if (!isExplicitBlock) {
                        branch.result.statements.singleOrNull() as? FirWhenExpression
                    } else {
                        null
                    }
                    if (nestedIf != null && nestedIf.isIfExpression) {
                        visitIfChain(nestedIf, isElseIf = true)
                    } else {
                        complexity++
                        nestAround { branch.result.accept(this) }
                    }
                } else {
                    if (isElseIf || index > 0) {
                        complexity++
                    } else {
                        addComplexity()
                    }
                    condition.accept(this)
                    nestAround { branch.result.accept(this) }
                }
            }
        }

        override fun visitWhileLoop(whileLoop: FirWhileLoop) {
            addComplexity()
            whileLoop.condition.accept(this)
            nestAround { whileLoop.block.accept(this) }
        }

        override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
            addComplexity()
            nestAround { doWhileLoop.block.accept(this) }
            doWhileLoop.condition.accept(this)
        }

        override fun visitCatch(catch: FirCatch) {
            addComplexity()
            nestAround { catch.block.accept(this) }
        }

        override fun visitBreakExpression(breakExpression: FirBreakExpression) {
            if (hasExplicitLabel(breakExpression)) {
                complexity++
            }
            breakExpression.acceptChildren(this)
        }

        override fun visitContinueExpression(continueExpression: FirContinueExpression) {
            if (hasExplicitLabel(continueExpression)) {
                complexity++
            }
            continueExpression.acceptChildren(this)
        }

        override fun visitReturnExpression(returnExpression: FirReturnExpression) {
            if (hasExplicitLabel(returnExpression)) {
                complexity++
            }
            returnExpression.acceptChildren(this)
        }

        private fun hasExplicitLabel(jump: FirJump<*>): Boolean {
            val jumpSource = jump.source ?: return false
            if (jumpSource.kind != KtRealSourceElementKind) return false
            return jumpSource.lighterASTNode
                .getChildren(jumpSource.treeStructure)
                .any { it.tokenType == KtNodeTypes.LABEL_QUALIFIER }
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            if (isRecursiveCall(functionCall)) {
                complexity++
            }
            functionCall.acceptChildren(this)
        }

        private fun isRecursiveCall(call: FirFunctionCall): Boolean {
            val resolved = call.calleeReference.toResolvedCallableSymbol()
            return resolved != null && resolved == givenFunction.symbol
        }

        override fun visitBooleanOperatorExpression(booleanOperatorExpression: FirBooleanOperatorExpression) {
            if (booleanOperatorExpression !in visitedBooleanOps) {
                val ops = mutableListOf<BooleanOpEntry>()
                collectBooleanOps(booleanOperatorExpression, enclosed = false, ops = ops)
                scoreBooleanOps(ops)
            }
            booleanOperatorExpression.acceptChildren(this)
        }

        private fun collectBooleanOps(
            expression: FirExpression,
            enclosed: Boolean,
            ops: MutableList<BooleanOpEntry>,
        ) {
            when (expression) {
                is FirBooleanOperatorExpression -> {
                    visitedBooleanOps.add(expression)
                    val isParenthesized = enclosed || isParenthesizedInLightTree(expression)
                    collectBooleanOps(expression.leftOperand, enclosed = false, ops = ops)
                    ops.add(BooleanOpEntry(expression.kind, isParenthesized))
                    collectBooleanOps(expression.rightOperand, enclosed = false, ops = ops)
                }

                is FirFunctionCall -> {
                    if (isBooleanNotCall(expression)) {
                        val receiver = expression.explicitReceiver ?: expression.dispatchReceiver
                        if (receiver != null) {
                            val wrapsLogicalOp = receiver is FirBooleanOperatorExpression
                            collectBooleanOps(receiver, enclosed = wrapsLogicalOp, ops = ops)
                        }
                    }
                }

                else -> {
                    // non-boolean subexpressions do not contribute logical operators to this chain
                }
            }
        }

        private fun isBooleanNotCall(call: FirFunctionCall): Boolean {
            if (call.calleeReference.name.asString() != "not") return false
            val symbol = call.calleeReference.toResolvedCallableSymbol()
            return symbol == null || symbol.callableId?.asSingleFqName()?.asString() == "kotlin.Boolean.not"
        }

        private fun isParenthesizedInLightTree(expression: FirExpression): Boolean {
            val tree = lightTree ?: return false
            val node = expression.source?.lighterASTNode ?: return false
            return tree.parent(node)?.tokenType == KtNodeTypes.PARENTHESIZED
        }

        private fun scoreBooleanOps(entries: List<BooleanOpEntry>) {
            var lastOp: LogicOperationKind? = null
            for (entry in entries) {
                if (lastOp == null || lastOp != entry.op || entry.isEnclosed) {
                    complexity++
                }
                lastOp = entry.op
            }
        }
    }

    companion object {

        /**
         * Calculates the total cognitive complexity across all functions declared within [element]
         * (a file, class, or function).
         */
        fun calculate(element: FirElement, lightTree: LightTreeContext? = null): Int {
            val visitor = CognitiveComplexity(lightTree)
            element.accept(visitor)
            return visitor.complexity
        }
    }
}
