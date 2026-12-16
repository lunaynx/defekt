package dev.defekt.rules.coroutines

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * Report usages of `GlobalScope.launch` and `GlobalScope.async`. It is highly discouraged by the Kotlin documentation:
 *
 * > Global scope is used to launch top-level coroutines which are operating on the whole application lifetime and are
 * > not cancelled prematurely.
 *
 * > Application code usually should use an application-defined CoroutineScope. Using async or launch on the instance
 * > of GlobalScope is highly discouraged.
 *
 * See https://kotlin.github.io/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/-global-scope/
 *
 * <noncompliant>
 * fun foo() {
 *     GlobalScope.launch { delay(1_000L) }
 * }
 * </noncompliant>
 *
 * <compliant>
 * val scope = CoroutineScope(Dispatchers.Default)
 *
 * fun foo() {
 *     scope.launch { delay(1_000L) }
 * }
 *
 * fun onDestroy() {
 *     scope.cancel()
 * }
 * </compliant>
 */
class GlobalCoroutineUsage(config: Config) :
    Rule(config, "The usage of the `GlobalScope` instance is highly discouraged.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        val receiver = functionCall.explicitReceiver
        val isGlobalScope = receiver != null &&
            (receiver.resolvedType.classId == GLOBAL_SCOPE_CLASS_ID ||
                lightTree?.sourceTextOf(receiver) == "GlobalScope")
        if (isGlobalScope && functionCall.calleeReference.name.asString() in COROUTINE_BUILDERS) {
            report(functionCall, MESSAGE)
        }
        visitElement(functionCall)
    }

    companion object {
        private const val MESSAGE =
            "This use of GlobalScope should be replaced by `CoroutineScope` or `coroutineScope`."
        private val GLOBAL_SCOPE_CLASS_ID = ClassId.topLevel(FqName("kotlinx.coroutines.GlobalScope"))
        private val COROUTINE_BUILDERS = setOf("launch", "async")
    }
}
