package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isSubtypeOf
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * Reports unreachable catch blocks.
 * Catch blocks can be unreachable if the exception has already been caught in the block above.
 *
 * <noncompliant>
 * fun test() {
 *     try {
 *         foo()
 *     } catch (t: Throwable) {
 *         bar()
 *     } catch (e: Exception) {
 *         // Unreachable
 *         baz()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun test() {
 *     try {
 *         foo()
 *     } catch (e: Exception) {
 *         baz()
 *     } catch (t: Throwable) {
 *         bar()
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UnreachableCatchBlock(config: Config) :
    Rule(
        config,
        "Unreachable catch block detected.",
    ) {

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        super.visitTryExpression(tryExpression)

        val catches = tryExpression.catches
        if (catches.size < 2) return

        val previousTypes = mutableListOf<ConeKotlinType>()
        for (catchClause in catches) {
            val catchType = catchClause.catchTypeOrNull() ?: continue
            if (previousTypes.any { prevType -> catchType.isSubtypeOf(prevType, session) }) {
                report(catchClause, "This catch block is unreachable.")
            }
            val _ = previousTypes.add(catchType)
        }
    }

    private fun FirCatch.catchTypeOrNull(): ConeKotlinType? =
        parameter.returnTypeRef.coneTypeOrNull
}
