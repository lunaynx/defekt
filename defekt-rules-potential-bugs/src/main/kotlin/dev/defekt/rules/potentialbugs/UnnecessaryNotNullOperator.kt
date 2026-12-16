package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.canBeNull
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Reports unnecessary not-null operator usage (!!) that can be removed by the user.
 *
 * <noncompliant>
 * val a = 1
 * val b = a!!
 * </noncompliant>
 *
 * <compliant>
 * val a = 1
 * val b = a
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class UnnecessaryNotNullOperator(config: Config) :
    Rule(
        config,
        "Unnecessary not-null unary operator (!!) detected.",
    ) {

    override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
        super.visitCheckNotNullCall(checkNotNullCall)

        val operandType = checkNotNullCall.argument.resolvedType
        if (operandType is ConeErrorType || operandType.hasError()) return

        if (!operandType.canBeNull(session)) {
            val text = lightTree?.sourceTextOf(checkNotNullCall) ?: fileContext.signatureOf(checkNotNullCall)
            report(
                Finding(
                    Entity.from(checkNotNullCall, fileContext),
                    "$text contains an unnecessary not-null (!!) operators",
                )
            )
        }
    }
}
