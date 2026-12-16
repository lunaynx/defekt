package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression

/**
 * This rule reports all cases where exceptions are thrown from a `finally` block. Throwing exceptions from a `finally`
 * block should be avoided as it can lead to confusion and discarded exceptions.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } finally {
 *         throw IOException()
 *     }
 * }
 * </noncompliant>
 */
@ActiveByDefault(since = "1.16.0")
class ThrowingExceptionFromFinally(config: Config) :
    Rule(
        config,
        "Do not throw an exception within a finally statement. This can discard exceptions and is confusing.",
    ) {

    private var finallyDepth = 0

    override fun preVisit(root: FirFile) {
        finallyDepth = 0
    }

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        tryExpression.tryBlock.accept(this)
        tryExpression.catches.forEach { it.accept(this) }
        tryExpression.finallyBlock?.let { finallyBlock ->
            finallyDepth++
            try {
                finallyBlock.accept(this)
            } finally {
                finallyDepth--
            }
        }
    }

    override fun visitThrowExpression(throwExpression: FirThrowExpression) {
        if (finallyDepth > 0) {
            report(throwExpression, description)
        }
        visitElement(throwExpression)
    }
}
