package dev.defekt.rules.coroutines

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isCoroutineScope
import dev.defekt.fir.utils.isSuspend
import dev.defekt.fir.utils.modifierList
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Suspend functions that use `CoroutineScope` as receiver should not be marked as `suspend`.
 * A `CoroutineScope` provides structured concurrency via its `coroutineContext`. A `suspend`
 * function also has its own `coroutineContext`, which is now ambiguous and mixed with the
 * receiver`s.
 *
 * See https://kotlinlang.org/docs/coroutines-basics.html#scope-builder-and-concurrency
 *
 * <noncompliant>
 * suspend fun CoroutineScope.foo() {
 *     launch {
 *         delay(1.seconds)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun CoroutineScope.foo() {
 *     launch {
 *         delay(1.seconds)
 *     }
 * }
 *
 * // Alternative
 * suspend fun foo() = coroutineScope {
 *     launch {
 *         delay(1.seconds)
 *     }
 * }
 * </compliant>
 */
@Alias("SuspendFunctionOnCoroutineScope")
class SuspendFunWithCoroutineScopeReceiver(config: Config) :
    Rule(
        config,
        "The `suspend` modifier should not be used for functions that use a CoroutinesScope as receiver. You should " +
            "use suspend functions without the receiver or use plain functions and use coroutineScope { } instead.",
    ) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        visitElement(namedFunction)
        if (!namedFunction.isSuspend) return
        val isCoroutineScope = namedFunction.receiverParameter?.typeRef?.coneTypeOrNull
            ?.isCoroutineScope(session) == true
        if (isCoroutineScope) {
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
    }

    companion object {
        private const val MESSAGE = "`suspend` function uses CoroutineScope as receiver."
    }
}
