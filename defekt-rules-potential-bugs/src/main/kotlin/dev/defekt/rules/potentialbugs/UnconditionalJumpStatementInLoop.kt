package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isForLoop
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirBreakExpression
import org.jetbrains.kotlin.fir.expressions.FirContinueExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirStatement
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Reports loops which contain jump statements that jump regardless of any conditions.
 * This implies that the loop is only executed once and thus could be rewritten without a
 * loop altogether.
 *
 * <noncompliant>
 * for (i in 1..2) break
 * </noncompliant>
 *
 * <compliant>
 * for (i in 1..2) {
 *     if (i == 1) break
 * }
 * </compliant>
 */
class UnconditionalJumpStatementInLoop(config: Config) :
    Rule(config, "An unconditional jump statement in a loop is useless. The loop itself is only executed once.") {

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        checkLoop(whileLoop)
        super.visitWhileLoop(whileLoop)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        checkLoop(doWhileLoop)
        super.visitDoWhileLoop(doWhileLoop)
    }

    private fun checkLoop(loop: FirLoop) {
        if (loop.hasUnconditionalJumpStatement()) {
            report(
                loop,
                "This loop contains an unconditional " +
                    "jump expression which " +
                    "essentially renders it useless as it will exit the loop during the first iteration.",
            )
        }
    }

    private fun FirLoop.hasUnconditionalJumpStatement(): Boolean {
        val label = label?.name
        val statements = directBodyStatements()
        if (statements.isEmpty()) return false

        for (index in statements.indices) {
            val statement = statements[index]
            if (label != null && statement.containsContinueToLabel(label)) {
                return false
            }
            if (statement.isUnconditionalJumpStatement(statements, index)) {
                return true
            }
        }
        return false
    }

    private fun FirLoop.directBodyStatements(): List<FirStatement> {
        if (isForLoop) {
            // desugared for-loop blocks prepend loop variable declarations before the body block/statement
            val body = block.statements.lastOrNull() ?: return emptyList()
            return if (body is FirBlock && body.source?.kind !is KtFakeSourceElementKind.DesugaredForLoop) {
                body.statements
            } else {
                listOf(body)
            }
        }
        return block.statements
    }

    private fun FirStatement.isUnconditionalJumpStatement(
        siblings: List<FirStatement>,
        index: Int,
    ): Boolean =
        when (this) {
            is FirBreakExpression, is FirContinueExpression -> true
            is FirReturnExpression -> !isFollowedByElvisJump() && !isAfterConditionalJumpStatement(siblings, index)
            else -> false
        }

    private fun FirReturnExpression.isFollowedByElvisJump(): Boolean {
        val elvis = result as? FirElvisExpression ?: return false
        val rhs = elvis.rhs.unwrapSingleBlock()
        return rhs is FirBreakExpression || rhs is FirContinueExpression
    }

    private fun FirExpression.unwrapSingleBlock(): FirElement =
        if (this is FirBlock && statements.size == 1) statements.single() else this

    private fun isAfterConditionalJumpStatement(siblings: List<FirStatement>, index: Int): Boolean {
        for (prevIndex in 0 until index) {
            if (siblings[prevIndex].containsAnyJumpStatement()) {
                return true
            }
        }
        return false
    }

    private fun FirElement.containsAnyJumpStatement(): Boolean {
        var found = false
        accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (found) return
                    when (element) {
                        is FirBreakExpression, is FirContinueExpression -> {
                            found = true
                            return
                        }
                        is FirReturnExpression -> {
                            if (!element.isFollowedByElvisJump()) {
                                found = true
                                return
                            }
                        }
                    }
                    element.acceptChildren(this)
                }
            },
        )
        return found
    }

    private fun FirElement.containsContinueToLabel(label: String): Boolean {
        var found = false
        accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitContinueExpression(continueExpression: FirContinueExpression) {
                    if (continueExpression.target.labelName == label) {
                        found = true
                        return
                    }
                    super.visitContinueExpression(continueExpression)
                }
            },
        )
        return found
    }
}
