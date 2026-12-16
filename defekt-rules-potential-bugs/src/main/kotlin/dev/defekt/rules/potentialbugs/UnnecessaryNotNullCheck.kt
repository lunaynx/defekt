package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isNullable
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Reports unnecessary not-null checks with `requireNotNull` or `checkNotNull` that can be removed by the user.
 *
 * <noncompliant>
 * var string = "foo"
 * println(requireNotNull(string))
 * </noncompliant>
 *
 * <compliant>
 * var string : String? = "foo"
 * println(requireNotNull(string))
 * </compliant>
 */
class UnnecessaryNotNullCheck(config: Config) :
    Rule(
        config,
        "Remove unnecessary not-null checks on non-null types.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val callableId = functionCall.calleeSymbol()?.callableId ?: return
        if (callableId !in notNullCheckFunctionFqNames) return

        val rawArgument = functionCall.argumentListExpressions().firstOrNull() ?: return
        val argument = (rawArgument as? FirNamedArgumentExpression)?.expression ?: rawArgument

        if (functionCall.resolvedType.isNullable(session)) return
        if (argument.resolvedType.isNullable(session)) return

        val calleeText = functionCall.calleeReference.source?.let { lightTree?.textOf(it.lighterASTNode) }
            ?: functionCall.calleeReference.name.asString()
        val argumentText = lightTree?.sourceTextOf(argument) ?: argument.toString()

        report(
            functionCall,
            "Using `$calleeText` on non-null `$argumentText` is unnecessary",
        )
    }

    companion object {
        private val notNullCheckFunctionFqNames = listOf(
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("requireNotNull")),
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("checkNotNull")),
        )
    }
}
