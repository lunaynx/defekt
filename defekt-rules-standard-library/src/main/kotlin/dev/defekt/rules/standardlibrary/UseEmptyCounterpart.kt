package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Instantiation of an object's "empty" state should use the object's "empty" initializer for clarity purposes.
 *
 * <noncompliant>
 * arrayOf()
 * listOf() // or listOfNotNull()
 * mapOf()
 * sequenceOf()
 * setOf()
 * </noncompliant>
 *
 * <compliant>
 * emptyArray()
 * emptyList()
 * emptyMap()
 * emptySequence()
 * emptySet()
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class UseEmptyCounterpart(config: Config) :
    Rule(
        config,
        """Instantiation of an object's "empty" state should use the object's "empty" initializer."""
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        if (functionCall.source?.kind != KtRealSourceElementKind) return

        val callableId = functionCall.calleeSymbol()?.callableId ?: return
        val emptyCounterpart = emptyCounterParts[callableId] ?: return

        if (functionCall.hasNoArguments()) {
            val message = "${callableId.callableName.asString()} can be replaced with $emptyCounterpart"
            report(functionCall, message)
        }
    }

    private fun FirFunctionCall.hasNoArguments(): Boolean =
        argumentListExpressions().all { it is FirVarargArgumentsExpression && it.arguments.isEmpty() }

    companion object {
        private val emptyCounterParts = mapOf(
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("arrayOf")) to "emptyArray",
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("listOf")) to "emptyList",
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("listOfNotNull")) to "emptyList",
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("mapOf")) to "emptyMap",
            CallableId(StandardClassIds.BASE_SEQUENCES_PACKAGE, Name.identifier("sequenceOf")) to "emptySequence",
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("setOf")) to "emptySet",
        )
    }
}
