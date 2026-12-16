package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isIfExpression
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.FirSuperReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Functions should have clear `throw` statements. Functions with many `throw` statements can be harder to read and lead
 * to confusion. Instead, prefer limiting the number of `throw` statements in a function.
 *
 * <noncompliant>
 * fun foo(i: Int) {
 *     when (i) {
 *         1 -> throw IllegalArgumentException()
 *         2 -> throw IllegalArgumentException()
 *         3 -> throw IllegalArgumentException()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(i: Int) {
 *     when (i) {
 *         1,2,3 -> throw IllegalArgumentException()
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class ThrowsCount(config: Config) : Rule(config, "Restrict the number of throw statements in methods.") {

    @Configuration("maximum amount of throw statements in a method")
    private val max: Int by config(2)

    @Configuration("if set to true, guard clauses do not count towards the allowed throws count")
    private val excludeGuardClauses: Boolean by config(false)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        val body = namedFunction.body ?: return
        if (body.source?.elementType != KtNodeTypes.BLOCK) return

        val statements = if (excludeGuardClauses) {
            yieldStatementsSkippingGuardClauses(body)
        } else {
            body.statements.asSequence()
        }

        val countOfThrows = statements.sumOf(::countThrowsInStatement)

        if (countOfThrows > max) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "Too many throw statements in the function" +
                        " ${namedFunction.name.asString()}. The maximum number of allowed throw statements is $max.",
                )
            )
        }
    }

    private fun yieldStatementsSkippingGuardClauses(body: FirBlock): Sequence<FirStatement> = sequence {
        var firstNonGuardFound = false
        for (statement in body.statements) {
            if (firstNonGuardFound) {
                yield(statement)
            } else if (
                !statement.isThrowGuardClause() &&
                !statement.isSuperCall() &&
                statement !is FirProperty
            ) {
                firstNonGuardFound = true
                yield(statement)
            }
        }
    }

    private fun FirStatement.isThrowGuardClause(): Boolean {
        val firstThrow = findFirstThrow(this) ?: return false
        return isIfConditionGuardClause(firstThrow) || isElvisOperatorGuardClause(firstThrow)
    }

    private fun FirStatement.isIfConditionGuardClause(descendantThrow: FirThrowExpression): Boolean {
        val ifExpr = this as? FirWhenExpression ?: return false
        if (!ifExpr.isIfExpression) return false
        val hasRealElse = ifExpr.branches.any {
            it.condition is FirElseIfTrueCondition && it.source?.kind == KtRealSourceElementKind
        }
        if (hasRealElse) return false
        val thenResult = ifExpr.branches.firstOrNull()?.result ?: return false
        return descendantThrow === thenResult.statements.lastOrNull()
    }

    private fun FirStatement.isElvisOperatorGuardClause(descendantThrow: FirThrowExpression): Boolean {
        var matched = false
        accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (matched) return
                    element.acceptChildren(this)
                }

                override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
                    if (elvisExpression.rhs === descendantThrow) {
                        matched = true
                        return
                    }
                    super.visitElvisExpression(elvisExpression)
                }
            }
        )
        return matched
    }

    private fun FirStatement.isSuperCall(): Boolean =
        this is FirQualifiedAccessExpression && explicitReceiver is FirSuperReceiverExpression

    private fun findFirstThrow(root: FirElement): FirThrowExpression? {
        var first: FirThrowExpression? = null
        root.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (first != null) return
                    element.acceptChildren(this)
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    if (first == null) {
                        first = throwExpression
                    }
                }
            }
        )
        return first
    }

    private fun countThrowsInStatement(statement: FirStatement): Int {
        var count = 0
        statement.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                    // nested named functions are counted independently
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    count++
                    super.visitThrowExpression(throwExpression)
                }
            }
        )
        return count
    }
}
