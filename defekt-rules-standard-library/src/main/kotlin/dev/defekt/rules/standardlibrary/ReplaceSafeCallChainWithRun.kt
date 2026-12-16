package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isNullable
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Chains of safe calls on non-nullable types are redundant and can be removed by enclosing the redundant safe calls in
 * a `run {}` block. This improves code coverage and reduces cyclomatic complexity as redundant null checks are removed.
 *
 * This rule only checks from the end of a chain and works backwards, so it won't recommend inserting run blocks in the
 * middle of a safe call chain as that is likely to make the code more difficult to understand.
 *
 * The rule will check for every opportunity to replace a safe call when it sits at the end of a chain, even if there's
 * only one, as that will still improve code coverage and reduce cyclomatic complexity.
 *
 * <noncompliant>
 * val x = System.getenv()
 *     ?.getValue("HOME")
 *     ?.toLowerCase()
 *     ?.split("/") ?: emptyList()
 * </noncompliant>
 *
 * <compliant>
 * val x = getenv()?.run {
 *     getValue("HOME")
 *         .toLowerCase()
 *         .split("/")
 * } ?: emptyList()
 * </compliant>
 */
class ReplaceSafeCallChainWithRun(config: Config) :
    Rule(
        config,
        "Chains of safe calls on non-nullable types can be surrounded with `run {}`.",
    ) {

    private val nonEndSafeCalls = mutableSetOf<FirSafeCallExpression>()

    override fun preVisit(root: FirFile) {
        nonEndSafeCalls.clear()
    }

    override fun postVisit(root: FirFile) {
        nonEndSafeCalls.clear()
    }

    override fun visitSafeCallExpression(safeCallExpression: FirSafeCallExpression) {
        val innerSafeCall = safeCallExpression.receiver.unwrapSmartcastExpression() as? FirSafeCallExpression
        if (innerSafeCall != null) {
            nonEndSafeCalls += innerSafeCall
        }

        super.visitSafeCallExpression(safeCallExpression)

        // only inspect the last safe call in a chain
        if (safeCallExpression in nonEndSafeCalls) return

        var counter = 0
        var receiver = safeCallExpression.receiver.unwrapSmartcastExpression()
        while (receiver is FirSafeCallExpression) {
            val selectorExpr = receiver.selector as? FirExpression
            val canBeNull = selectorExpr != null && selectorExpr.resolvedType.isNullable(session)
            if (canBeNull) break
            counter++
            receiver = receiver.receiver.unwrapSmartcastExpression()
        }

        if (counter >= 1) {
            report(safeCallExpression, description)
        }
    }
}
