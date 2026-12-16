package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression

/**
 * This rule reports all exceptions that are caught and then later re-thrown without modification.
 * It ignores cases:
 * 1. When caught exceptions that are rethrown if there is work done before that.
 * 2. When there are more than one catch in try block and at least one of them has some work.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         throw e
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         throw MyException(e)
 *     }
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         print(e)
 *         throw e
 *     }
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         print(e.message)
 *         throw e
 *     }
 *
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         throw e
 *     } catch (e: Exception) {
 *         print(e.message)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class RethrowCaughtException(config: Config) : Rule(config, "Do not rethrow a caught exception of the same type.") {

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        tryExpression.catches
            .map { violatingThrowExpressionFrom(it) }
            .takeLastWhile { it != null }
            .forEach { violation ->
                violation?.let { report(it, description) }
            }
        visitElement(tryExpression)
    }

    private fun violatingThrowExpressionFrom(catch: FirCatch): FirThrowExpression? {
        val firstStatement = catch.block.statements.firstOrNull() as? FirThrowExpression ?: return null
        val thrown = when (val exception = firstStatement.exception) {
            is FirSmartCastExpression -> exception.originalExpression
            else -> exception
        } as? FirPropertyAccessExpression ?: return null

        return if (thrown.resolvedCallableSymbol() == catch.parameter.symbol) {
            firstStatement
        } else {
            null
        }
    }
}
