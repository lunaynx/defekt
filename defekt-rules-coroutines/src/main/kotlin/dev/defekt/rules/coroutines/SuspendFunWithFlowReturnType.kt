package dev.defekt.rules.coroutines

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isFlow
import dev.defekt.fir.utils.isSuspend
import dev.defekt.fir.utils.modifierList
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Functions that return `Flow` from `kotlinx.coroutines.flow` should not be marked as `suspend`.
 * `Flows` are intended to be cold observable streams. The act of simply invoking a function that
 * returns a `Flow`, should not have any side effects. Only once collection begins against the
 * returned `Flow`, should work actually be done.
 *
 * See https://kotlinlang.org/docs/flow.html#flows-are-cold
 *
 * <noncompliant>
 * suspend fun observeSignals(): Flow<Unit> {
 *     val pollingInterval = getPollingInterval() // Done outside of the flow builder block.
 *     return flow {
 *         while (true) {
 *             delay(pollingInterval)
 *             emit(Unit)
 *         }
 *     }
 * }
 *
 * private suspend fun getPollingInterval(): Long {
 *     // Return the polling interval from some repository
 *     // in a suspending manner.
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun observeSignals(): Flow<Unit> {
 *     return flow {
 *         val pollingInterval = getPollingInterval() // Moved into the flow builder block.
 *         while (true) {
 *             delay(pollingInterval)
 *             emit(Unit)
 *         }
 *     }
 * }
 *
 * private suspend fun getPollingInterval(): Long {
 *     // Return the polling interval from some repository
 *     // in a suspending manner.
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class SuspendFunWithFlowReturnType(config: Config) :
    Rule(
        config,
        "The `suspend` modifier should not be used for functions that return a Coroutines Flow type. Flows are cold " +
            "streams and invoking a function that returns one should not produce any side effects.",
    ) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        visitElement(namedFunction)
        if (!namedFunction.isSuspend) return
        if (namedFunction.returnTypeRef.coneTypeOrNull?.isFlow(session) != true) return

        val suspendNode = namedFunction.source?.lighterASTNode?.let { node ->
            lightTree?.modifierList(node)?.let { mods ->
                lightTree?.firstChildOfType(mods, KtTokens.SUSPEND_KEYWORD)
            }
        }
        if (suspendNode != null) {
            report(suspendNode, MESSAGE)
        } else {
            report(namedFunction, MESSAGE)
        }
    }

    companion object {
        private const val MESSAGE = "`suspend` function returns Coroutines Flow."
    }
}
