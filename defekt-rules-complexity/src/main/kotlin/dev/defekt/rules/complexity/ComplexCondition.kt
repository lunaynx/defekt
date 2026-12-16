package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isWhileLoop
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Complex conditions make it hard to understand which cases lead to the condition being true or false. To improve
 * readability and understanding of complex conditions consider extracting them into well-named functions or variables
 * and call those instead.
 *
 * <noncompliant>
 * val str = "foo"
 * val isFoo = if (str.startsWith("foo") && !str.endsWith("foo") && !str.endsWith("bar") && !str.endsWith("_")) {
 *     // ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * val str = "foo"
 * val isFoo = if (str.startsWith("foo") && hasCorrectEnding()) {
 *     // ...
 * }
 *
 * fun hasCorrectEnding() = return !str.endsWith("foo") && !str.endsWith("bar") && !str.endsWith("_")
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class ComplexCondition(config: Config) :
    Rule(config, "Complex conditions should be simplified and extracted into well-named methods if necessary.") {

    @Configuration("Maximum allowed number of conditions.")
    private val allowedConditions: Int by config(defaultValue = 3)

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        if (whenExpression.isIfExpression) {
            for (branch in whenExpression.branches) {
                if (branch.condition !is FirElseIfTrueCondition) {
                    checkIfComplex(branch.condition)
                }
            }
        }
        super.visitWhenExpression(whenExpression)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        checkIfComplex(doWhileLoop.condition)
        super.visitDoWhileLoop(doWhileLoop)
    }

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        if (whileLoop.isWhileLoop) {
            checkIfComplex(whileLoop.condition)
        }
        super.visitWhileLoop(whileLoop)
    }

    private fun checkIfComplex(condition: FirExpression) {
        var logicalOperators = 0
        condition.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitBooleanOperatorExpression(
                    booleanOperatorExpression: FirBooleanOperatorExpression,
                ) {
                    logicalOperators++
                    booleanOperatorExpression.acceptChildren(this)
                }
            },
        )

        if (logicalOperators == 0) return

        val count = logicalOperators + 1
        if (count > allowedConditions) {
            report(
                Finding(
                    Entity.from(condition, fileContext),
                    "This condition is too complex ($count). " +
                        "The defined maximum number of allowed conditions is set to '$allowedConditions'",
                ),
            )
        }
    }
}
