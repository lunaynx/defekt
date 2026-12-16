package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isBooleanLiteral
import dev.defekt.fir.utils.isEqualsFunction
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.literalValueOrNull
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Reports `equals()` methods which will always return true or false.
 *
 * Equals methods should always report if some other object is equal to the current object.
 * See the Kotlin documentation for Any.equals(other: Any?):
 * https://kotlinlang.org/api/latest/jvm/stdlib/kotlin/-any/equals.html
 *
 * <noncompliant>
 * override fun equals(other: Any?): Boolean {
 *     return true
 * }
 * </noncompliant>
 *
 * <compliant>
 * override fun equals(other: Any?): Boolean {
 *     return this === other
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class EqualsAlwaysReturnsTrueOrFalse(config: Config) :
    Rule(
        config,
        "Having an `equals()` method that always returns true or false is not a good idea. " +
            "It does not follow the contract of this method. " +
            "Consider a good default implementation (e.g. `this == other`)."
    ) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (namedFunction.source?.kind != KtRealSourceElementKind) return
        if (namedFunction.isOverride && namedFunction.isEqualsFunction && namedFunction.returnsBooleanConstant()) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "This equals function always returns the same " +
                        "result regardless of the input parameters."
                )
            )
        }
    }

    private fun FirNamedFunction.returnsBooleanConstant(): Boolean {
        val body = body ?: return false
        val directReturns = body.statements
            .filterIsInstance<FirReturnExpression>()
            .filter { it.target.labeledElement === this }
        val firstReturnResult = directReturns.firstOrNull()?.result ?: return false
        if (!firstReturnResult.isBooleanLiteral) return false

        val allReturns = collectReturnExpressions(body, this)
        if (allReturns.size == directReturns.size) return true

        val expectedValue = firstReturnResult.literalValueOrNull
        return allReturns.all { it.result.isBooleanLiteral && it.result.literalValueOrNull == expectedValue }
    }

    private fun collectReturnExpressions(
        body: FirBlock,
        targetFunction: FirNamedFunction,
    ): List<FirReturnExpression> {
        val returns = mutableListOf<FirReturnExpression>()
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitReturnExpression(returnExpression: FirReturnExpression) {
                    if (returnExpression.target.labeledElement === targetFunction) {
                        val _ = returns.add(returnExpression)
                    }
                    super.visitReturnExpression(returnExpression)
                }
            }
        )
        return returns
    }
}
