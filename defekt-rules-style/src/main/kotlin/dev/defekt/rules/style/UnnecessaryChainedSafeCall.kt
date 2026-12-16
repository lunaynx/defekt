package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isSafeCall
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Reports a null check on the result of one or more safe calls.
 * Move the same null check to the value that can be null. Later calls can then use `.`.
 * If several values can be null, choose the right check and message for each value.
 *
 * <noncompliant>
 * class A(val b: B?)
 * class B(val value: String)
 *
 * fun test(a: A) {
 *     val lateAssertion = a.b?.value!!
 *     val lateRequirementCheck = requireNotNull(a.b?.value)
 *     val lateStateCheck = checkNotNull(a.b?.value)
 * }
 * </noncompliant>
 *
 * <compliant>
 * class A(val b: B?)
 * class B(val value: String)
 *
 * fun test(a: A) {
 *     val earlyAssertion = a.b!!.value
 *     val earlyRequirementCheck = requireNotNull(a.b).value
 *     val earlyStateCheck = checkNotNull(a.b).value
 * }
 * </compliant>
 */
class UnnecessaryChainedSafeCall(config: Config) :
    Rule(
        config,
        "A null check occurs after a safe call chain. Check nullable values before later calls."
    ) {

    override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
        super.visitCheckNotNullCall(checkNotNullCall)
        val baseExpression = checkNotNullCall.argumentList.arguments.singleOrNull() ?: return
        if (!baseExpression.isSafeCall) return

        report(Finding(Entity.from(checkNotNullCall, fileContext), findingMessage("!!")))
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        val callableId = functionCall.calleeSymbol()?.callableId ?: return
        if (callableId !in kotlinNullCheckFunctions) return
        val checkedValue = functionCall.argumentListExpressions().firstOrNull() ?: return
        if (!checkedValue.isSafeCall) return

        report(Finding(Entity.from(functionCall, fileContext), findingMessage(callableId.callableName.asString())))
    }

    private fun findingMessage(check: String): String =
        "`$check` evaluates the result of the entire safe call chain. " +
            "Assert non-nullability on the specific nullable values before chaining further calls."

    companion object {
        private val kotlinNullCheckFunctions = setOf(
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("requireNotNull")),
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("checkNotNull")),
        )
    }
}
