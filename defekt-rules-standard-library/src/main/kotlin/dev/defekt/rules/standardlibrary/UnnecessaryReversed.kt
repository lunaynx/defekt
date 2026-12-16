package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds.BASE_COLLECTIONS_PACKAGE

/**
 * If a sort operation followed by a reverse operation or vise versa should be avoided, and both statements
 * should be replaced by single equivalent sort operation.
 *
 * <noncompliant>
 * listOf(1,2)
 *     .sorted()
 *     .asReversed()
 * </noncompliant>
 *
 * <compliant>
 * listOf(1,2)
 *     .sortedDescending()
 * </compliant>
 */
class UnnecessaryReversed(config: Config) :
    Rule(
        config,
        "Use single sort operation instead of sorting followed by a reverse operation or vise-versa, " +
            "eg. use `.sortedByDescending { .. }` instead of `.sortedBy { }.asReversed()`",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val callId = functionCall.calleeSymbol()?.callableId ?: return
        if (callId !in sortFunctions && callId !in reverseFunctions) return

        val parentCalls = previousCallsInChain(functionCall)
        val oppositeCalls = if (callId in sortFunctions) reverseFunctions else sortFunctions

        val parentCall = parentCalls.find { parentExpression ->
            parentExpression.calleeSymbol()?.callableId in oppositeCalls
        } ?: return

        val parentCallId = parentCall.calleeSymbol()?.callableId ?: return
        val sortCallUsed = if (parentCallId in sortFunctions) parentCallId else callId
        val isSequentialCall = parentCallId == parentCalls.lastOrNull()?.calleeSymbol()?.callableId

        val suggestion = oppositePairs[sortCallUsed]?.let {
            if (isSequentialCall) {
                "Replace `${parentCallId.callableName}().${callId.callableName}()` by a single `${it.callableName}()`"
            } else {
                "Replace `${callId.callableName}()` following `${parentCallId.callableName}()` by a " +
                    "single `${it.callableName}() call`"
            }
        } ?: description

        val callEntity = callEntityOf(functionCall)
        val parentEntity = callEntityOf(parentCall)
        report(
            Finding(
                entity = callEntity,
                message = suggestion,
                references = listOf(callEntity, parentEntity),
            ),
        )
    }

    private fun previousCallsInChain(call: FirFunctionCall): List<FirFunctionCall> {
        val result = mutableListOf<FirFunctionCall>()
        var current: FirExpression? = call.explicitReceiver?.unwrapSmartcastExpression()
        while (current != null) {
            when (current) {
                is FirFunctionCall -> {
                    result += current
                    current = current.explicitReceiver?.unwrapSmartcastExpression()
                }

                is FirSafeCallExpression -> {
                    val selectorCall = current.selector as? FirFunctionCall
                    if (selectorCall != null) {
                        result += selectorCall
                    }
                    current = current.receiver.unwrapSmartcastExpression()
                }

                is FirCheckedSafeCallSubject -> {
                    current = current.originalReceiverRef.value.unwrapSmartcastExpression()
                }

                is FirQualifiedAccessExpression -> {
                    current = current.explicitReceiver?.unwrapSmartcastExpression()
                }

                else -> break
            }
        }
        result.reverse()
        return result
    }

    private fun callEntityOf(call: FirFunctionCall): Entity {
        val tree = lightTree
        val node = call.source?.lighterASTNode
        val callNode = if (tree != null && node != null) {
            if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
                tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
            } else {
                node
            }
        } else {
            null
        }
        return if (callNode != null) {
            Entity.from(callNode, fileContext)
        } else {
            Entity.from(call, fileContext)
        }
    }

    companion object {
        private val reverseFunctions = listOf("reversed", "asReversed")
            .map { it.collectionsCall() }
            .toSet()

        private val sortFunctions = listOf("sortedBy", "sortedByDescending", "sorted", "sortedDescending")
            .map { it.collectionsCall() }
            .toSet()

        private val oppositePairs = mapOf(
            "sortedBy".collectionsCall() to "sortedByDescending".collectionsCall(),
            "sorted".collectionsCall() to "sortedDescending".collectionsCall(),
        ).let { map ->
            map + map.entries.associate { it.value to it.key }
        }

        private fun String.collectionsCall(): CallableId = CallableId(BASE_COLLECTIONS_PACKAGE, Name.identifier(this))
    }
}
