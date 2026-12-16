package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isUnit
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCall
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Reports all `return` statements in `finally` blocks.
 * Using `return` statements in `finally` blocks can discard and hide exceptions that are thrown in the `try` block.
 * Furthermore, this rule reports values from `finally` blocks, if the corresponding `try` is used as an expression.
 *
 * If your `try` block is inlined into the expression body and implicitly returns Unit, this rule will not raise a
 * finding because no value will be returned to the caller, and the contents of the finally block will still be run
 * as expected.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         throw MyException()
 *     } finally {
 *         return // prevents MyException from being propagated
 *     }
 * }
 *
 * val a: String = try {
 *     "s"
 * } catch (e: Exception) {
 *     "e"
 * } finally {
 *     // Implies assigning "f" to variable a, but the exception gets propagated first.
 *     // Misleading and not immediately obvious, this gets flagged!
 *     "f"
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun bar(thing: Thing): Unit = try {
 *     thing.doSomethingReturningUnit()
 * } finally {
 *     // Any exceptions will still be propagated, but the Unit-returning cleanup function will be called first
 *     thing.cleanUp()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class ReturnFromFinally(config: Config) :
    Rule(
        config,
        "Do not return within a finally statement. This can discard exceptions.",
    ) {

    @Configuration("ignores labeled return statements")
    private val ignoreLabeled: Boolean by config(false)

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        element.acceptChildren(this)
        val _ = parentStack.removeLast()
    }

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        val finallyBlock = tryExpression.finallyBlock
        if (finallyBlock != null) {
            if (isUsedAsExpression(tryExpression) &&
                finallyBlock.typeEqualsTo(tryExpression.resolvedType) &&
                finallyBlock.returnsNonUnitType()
            ) {
                report(
                    finallyBlock,
                    "Contents of the finally block do not affect the result of the expression.",
                )
            }

            reportReturnsInFinally(finallyBlock)
        }

        visitElement(tryExpression)
    }

    private fun reportReturnsInFinally(finallyBlock: FirBlock) {
        val localFunctions = hashSetOf<FirFunction>()
        finallyBlock.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (element is FirFunction) {
                        val _ = localFunctions.add(element)
                    }
                    element.acceptChildren(this)
                }

                override fun visitReturnExpression(returnExpression: FirReturnExpression) {
                    if (returnExpression.source?.kind is KtRealSourceElementKind &&
                        returnExpression.target.labeledElement !in localFunctions &&
                        canFilterLabeledExpression(returnExpression)
                    ) {
                        report(returnExpression, description)
                    }
                    visitElement(returnExpression)
                }
            },
        )
    }

    private fun canFilterLabeledExpression(returnExpression: FirReturnExpression): Boolean {
        if (!ignoreLabeled) return true
        val source = returnExpression.source ?: return returnExpression.target.labelName == null
        val tree = lightTree ?: return returnExpression.target.labelName == null
        return tree.firstChildOfType(source.lighterASTNode, KtNodeTypes.LABEL_QUALIFIER) == null
    }

    private fun isUsedAsExpression(expression: FirExpression): Boolean {
        var current: FirElement = expression
        for (index in parentStack.indices.reversed()) {
            val parent = parentStack[index]
            when (parent) {
                is FirReturnExpression -> return parent.result === current
                is FirVariable -> return parent.initializer === current || parent.delegate === current
                is FirVariableAssignment -> return parent.rValue === current
                is FirThrowExpression -> return parent.exception === current
                is FirLoop -> return parent.condition === current
                is FirWhenExpression -> return parent.subjectVariable?.initializer === current
                is FirWhenBranch -> {
                    if (parent.condition === current) return true
                    if (parent.result === current) {
                        current = parent
                        continue
                    }
                    return false
                }
                is FirTryExpression -> {
                    if (parent.finallyBlock === current) return false
                    current = parent
                    continue
                }
                is FirCatch -> {
                    if (parent.block === current) {
                        current = parent
                        continue
                    }
                    return false
                }
                is FirBlock -> {
                    if (parent.statements.lastOrNull() !== current) return false
                    current = parent
                    continue
                }
                is FirAnonymousFunction -> return true
                is FirFunction -> return false
                is FirCall, is FirQualifiedAccessExpression, is FirExpression -> return true
                else -> return false
            }
        }
        return false
    }

    private fun FirBlock.lastExpressionType(): ConeKotlinType? =
        (statements.lastOrNull() as? FirExpression)?.resolvedType

    private fun FirBlock.typeEqualsTo(type: ConeKotlinType): Boolean {
        if (statements.isEmpty()) return false
        return lastExpressionType() == type
    }

    private fun FirBlock.returnsNonUnitType(): Boolean {
        val lastType = lastExpressionType() ?: return false
        return !lastType.isUnit(session)
    }
}
