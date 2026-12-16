package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.analysis.checkers.expression.FirCastOperatorsChecker
import org.jetbrains.kotlin.fir.analysis.checkers.toTypeInfo
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.types.ConeErrorType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Reports casts that will never succeed.
 *
 * <noncompliant>
 * fun foo(s: String) {
 *     println(s as Int)
 * }
 *
 * fun bar(s: String) {
 *     println(s as? Int)
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(s: Any) {
 *     println(s as Int)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
@Alias("UNCHECKED_CAST")
class UnsafeCast(config: Config) :
    Rule(
        config,
        "Cast operator throws an exception if the cast is not possible.",
    ) {

    override fun visitTypeOperatorCall(typeOperatorCall: FirTypeOperatorCall) {
        if (typeOperatorCall.operation == FirOperation.AS || typeOperatorCall.operation == FirOperation.SAFE_AS) {
            checkCast(typeOperatorCall)
        }
        super.visitTypeOperatorCall(typeOperatorCall)
    }

    private fun checkCast(typeOperatorCall: FirTypeOperatorCall) {
        val lhsType = typeOperatorCall.argument.resolvedType
        val rhsType = typeOperatorCall.conversionTypeRef.coneTypeOrNull ?: return
        if (lhsType is ConeErrorType || lhsType.hasError() || rhsType is ConeErrorType || rhsType.hasError()) return

        val applicability = with(fileContext.checkerContext) {
            FirCastOperatorsChecker.checkGeneralApplicability(
                expression = typeOperatorCall,
                l = lhsType.toTypeInfo(session),
                r = rhsType.toTypeInfo(session),
            )
        }

        if (applicability == FirCastOperatorsChecker.Applicability.IMPOSSIBLE_CAST) {
            val lhsText = lightTree?.sourceTextOf(typeOperatorCall.argument)
                ?: fileContext.signatureOf(typeOperatorCall.argument)
            val rhsText = lightTree?.sourceTextOf(typeOperatorCall.conversionTypeRef)
                ?: fileContext.signatureOf(typeOperatorCall.conversionTypeRef)
            report(
                Finding(
                    Entity.from(typeOperatorCall, fileContext),
                    "$lhsText cast to $rhsText cannot succeed.",
                )
            )
        }
    }
}
