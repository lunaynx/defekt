package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.canBeNull
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Reports unnecessary safe call operators (`?.`) that can be removed by the user.
 *
 * <noncompliant>
 * val a: String = ""
 * val b = a?.length
 * </noncompliant>
 *
 * <compliant>
 * val a: String? = null
 * val b = a?.length
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class UnnecessarySafeCall(config: Config) :
    Rule(
        config,
        "Unnecessary safe call operator detected.",
    ) {

    override fun visitSafeCallExpression(safeCallExpression: FirSafeCallExpression) {
        super.visitSafeCallExpression(safeCallExpression)

        val receiverType = safeCallExpression.receiver.resolvedType
        if (receiverType is ConeErrorType || receiverType.hasError()) return

        if (!receiverType.canBeNull(session)) {
            val text = lightTree?.sourceTextOf(safeCallExpression) ?: fileContext.signatureOf(safeCallExpression)
            report(
                Finding(
                    Entity.from(safeCallExpression, fileContext),
                    "$text contains an unnecessary safe call operator",
                )
            )
        }
    }
}
