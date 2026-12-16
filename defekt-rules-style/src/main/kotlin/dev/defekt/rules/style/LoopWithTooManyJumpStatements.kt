package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirBreakExpression
import org.jetbrains.kotlin.fir.expressions.FirContinueExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Loops which contain multiple `break` or `continue` statements are hard to read and understand.
 * To increase readability they should be refactored into simpler loops.
 *
 * <noncompliant>
 * val strs = listOf("foo, bar")
 * for (str in strs) {
 *     if (str == "bar") {
 *         break
 *     } else {
 *         continue
 *     }
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.2.0")
class LoopWithTooManyJumpStatements(config: Config) :
    Rule(
        config,
        "The loop contains more than one break or continue statement. " +
            "The code should be refactored to increase readability.",
    ) {

    @Configuration("maximum allowed jumps in a loop")
    private val maxJumpCount: Int by config(1)

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        checkLoop(whileLoop)
        super.visitWhileLoop(whileLoop)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        checkLoop(doWhileLoop)
        super.visitDoWhileLoop(doWhileLoop)
    }

    private fun checkLoop(loop: FirLoop) {
        val source = loop.source
        if (source != null && source.elementType in LOOP_NODE_TYPES && countJumps(loop.block) > maxJumpCount) {
            val keywordNode = lightTree?.firstChildOfType(source.lighterASTNode, LOOP_KEYWORDS)
            val entity = if (keywordNode != null) {
                Entity(
                    signature = fileContext.signatureOf(keywordNode),
                    location = fileContext.locationOf(keywordNode),
                    source = fileContext.sourceElementOf(keywordNode),
                    element = loop,
                )
            } else {
                Entity.from(loop, fileContext)
            }
            report(Finding(entity, description))
        }
    }

    private fun countJumps(block: FirBlock): Int {
        var count = 0
        block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (element is FirLoop) {
                        return
                    }
                    if (element is FirBreakExpression || element is FirContinueExpression) {
                        count++
                    }
                    element.acceptChildren(this)
                }
            },
        )
        return count
    }

    companion object {
        private val LOOP_NODE_TYPES = setOf(KtNodeTypes.FOR, KtNodeTypes.WHILE, KtNodeTypes.DO_WHILE)
        private val LOOP_KEYWORDS = TokenSet.create(
            KtTokens.FOR_KEYWORD,
            KtTokens.WHILE_KEYWORD,
            KtTokens.DO_KEYWORD,
        )
    }
}
