package dev.defekt.rules.performance

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.contracts.description.LogicOperationKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import java.util.Collections
import java.util.IdentityHashMap

/**
 * This rule applies to unnecessary binary expressions, including those in `if` and `when` conditions, as well as all predicates.
 * Binary expressions with `||` and `&&` operator are checked.
 *
 * <noncompliant>
 * val foo = true
 * val bar = true
 *
 * if (foo || bar || foo) {
 * }
 * </noncompliant>
 *
 * <compliant>
 * val foo = true
 * if (foo) {
 * }
 * </compliant>
 */
class UnnecessaryPartOfBinaryExpression(config: Config) :
    Rule(config, "Detects unnecessary checks in binary expressions.") {

    private val visited: MutableSet<FirBooleanOperatorExpression> =
        Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        visited.clear()
    }

    override fun visitBooleanOperatorExpression(booleanOperatorExpression: FirBooleanOperatorExpression) {
        if (booleanOperatorExpression !in visited) {
            val expressions = collectOperands(booleanOperatorExpression, booleanOperatorExpression.kind)
                .mapNotNull { lightTree?.sourceTextOf(it)?.replace(WHITE_SPACE, "") }
            if (expressions.size != expressions.distinct().size) {
                report(Finding(Entity.from(booleanOperatorExpression, fileContext), description))
            }
        }
        super.visitBooleanOperatorExpression(booleanOperatorExpression)
    }

    private fun collectOperands(
        root: FirBooleanOperatorExpression,
        kind: LogicOperationKind,
    ): List<FirExpression> {
        val operands = mutableListOf<FirExpression>()
        fun collect(expression: FirExpression) {
            if (expression is FirBooleanOperatorExpression && expression.kind == kind) {
                val _ = visited.add(expression)
                collect(expression.leftOperand)
                collect(expression.rightOperand)
            } else {
                val _ = operands.add(expression)
            }
        }
        collect(root)
        return operands
    }

    companion object {
        private val WHITE_SPACE = "\\s".toRegex()
    }
}
