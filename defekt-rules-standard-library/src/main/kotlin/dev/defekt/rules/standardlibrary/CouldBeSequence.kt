package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Long chains of collection operations will have a performance penalty due to a new list being created for each call. Consider using sequences instead. Read more about this in the [documentation](https://kotlinlang.org/docs/sequences.html)
 *
 * <noncompliant>
 * listOf(1, 2, 3, 4).map { it*2 }.filter { it < 4 }.map { it*it }
 *
 * "a, b, c".split(",").dropWhile { it.isEmpty() }.drop(1).takeWhile { it.isNotBlank() }
 *
 * listOf(1, 2, 3, 4).asSequence().map { it*2 }.toList().filter { it < 4 }
 * </noncompliant>
 *
 * <compliant>
 * listOf(1, 2, 3, 4).asSequence().map { it*2 }.filter { it < 4 }.map { it*it }.toList()
 *
 * listOf(1, 2, 3, 4).map { it*2 }
 *
 * "a, b, c".splitToSequence(",").dropWhile { it.isEmpty() }.drop(1).takeWhile { it.isNotBlank() }
 * </compliant>
 */
class CouldBeSequence(config: Config) :
    Rule(
        config,
        "Several chained collection operations that should be a sequence.",
    ) {

    @Configuration("The maximum number of allowed chained collection operations.")
    private val allowedOperations: Int by config(defaultValue = 2)

    private val visitedCalls: MutableSet<FirFunctionCall> = Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        visitedCalls.clear()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall !in visitedCalls) {
            val chain = collectCallChain(functionCall)
            visitedCalls.addAll(chain)
            analyzeChain(chain)
        }
        super.visitFunctionCall(functionCall)
    }

    private fun collectCallChain(outermostCall: FirFunctionCall): List<FirFunctionCall> {
        val reversed = mutableListOf<FirFunctionCall>()
        var current: FirFunctionCall? = outermostCall
        while (current != null) {
            reversed.add(current)
            current = unwrapReceiverCall(current.explicitReceiver)
        }
        reversed.reverse()
        return reversed
    }

    private fun unwrapReceiverCall(receiver: FirExpression?): FirFunctionCall? =
        when (receiver) {
            is FirFunctionCall -> receiver
            is FirSafeCallExpression -> receiver.selector as? FirFunctionCall
            else -> null
        }

    private fun analyzeChain(chain: List<FirFunctionCall>) {
        var index = 0
        while (index < chain.size) {
            val call = chain[index]
            if (call.isSequenceToListCall()) {
                val following = chain.subList(index + 1, chain.size)
                if (following.any { it.isCallingCollectionFunPresentInSequenceReturningSequence() }) {
                    val callText = callSourceText(call)
                    val message = "$callText turns the sequence into a list, " +
                        "but the chain continues with operations that sequences also have."
                    report(call, message)
                    return
                }
                index++
                continue
            }

            if (!call.isCallingCollectionFunPresentInSequenceReturningSequence()) {
                index++
                continue
            }

            var end = index + 1
            while (end < chain.size && chain[end].isCallingCollectionFunPresentInSequenceReturningSequence()) {
                end++
            }
            val count = end - index
            if (count > allowedOperations) {
                val splitCall = chain.getOrNull(index - 1)?.takeIf { it.isStringSplitCall() }
                if (splitCall != null) {
                    val splitText = callSourceText(splitCall)
                    val message = "$splitText could be ${splitText.replaceFirst(SPLIT, SPLIT_TO_SEQUENCE)}"
                    report(splitCall, message)
                } else {
                    val callText = callSourceText(call)
                    val message = "$callText could be .asSequence().$callText"
                    report(call, message)
                }
            }
            index = end
        }
    }

    private fun FirFunctionCall.isSequenceToListCall(): Boolean =
        calleeSymbol()?.callableId == sequenceToListCallableId

    private fun FirFunctionCall.isStringSplitCall(): Boolean =
        calleeSymbol()?.callableId == splitCallableId

    private fun FirFunctionCall.isCallingCollectionFunPresentInSequenceReturningSequence(): Boolean {
        val callableId = calleeSymbol()?.callableId ?: return false
        if (callableId.callableName.asString() in listOfAllowedFunFromCollections) return false
        if (callableId.packageName != StandardClassIds.BASE_COLLECTIONS_PACKAGE) return false
        return session.symbolProvider
            .getTopLevelCallableSymbols(StandardClassIds.BASE_SEQUENCES_PACKAGE, callableId.callableName)
            .any { it.resolvedReturnType.classId == StandardClassIds.Sequence }
    }

    private fun callSourceText(call: FirFunctionCall): String {
        val tree = lightTree ?: return "${call.calleeReference.name.asString()}()"
        val node = call.source?.lighterASTNode ?: return "${call.calleeReference.name.asString()}()"
        val callNode = if (
            node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
            node.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
        ) {
            tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION } ?: node
        } else {
            node
        }
        return tree.textOf(callNode)
    }

    companion object {
        private const val SPLIT = "split"
        private const val SPLIT_TO_SEQUENCE = "splitToSequence"
        private val splitCallableId = CallableId(StandardClassIds.BASE_TEXT_PACKAGE, Name.identifier(SPLIT))
        private val sequenceToListCallableId =
            CallableId(StandardClassIds.BASE_SEQUENCES_PACKAGE, Name.identifier("toList"))
        private val listOfAllowedFunFromCollections = setOf("asSequence")
    }
}
