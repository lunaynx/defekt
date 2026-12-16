package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

/**
 * Reports all calls to explicitly trigger the Garbage Collector.
 * Code should work independently of the garbage collector and should not require the GC to be triggered in certain
 * points in time.
 *
 * <noncompliant>
 * System.gc()
 * Runtime.getRuntime().gc()
 * System.runFinalization()
 * </noncompliant>
 */
@ActiveByDefault(since = "1.0.0")
class ExplicitGarbageCollectionCall(config: Config) :
    Rule(
        config,
        "Don't try to be smarter than the JVM. Your code should work independently whether the garbage " +
            "collector is disabled or not. If you face memory issues, " +
            "try tuning the JVM options instead of relying on code itself."
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val fqName = functionCall.calleeSymbol()?.fqName() ?: return
        if (fqName in GC_CALLS) {
            val receiverText = functionCall.explicitReceiver?.let { lightTree?.sourceTextOf(it) }
                ?: fqName.substringBeforeLast('.')
            report(
                functionCall,
                "An explicit call to the Garbage Collector as in $receiverText should not be made."
            )
        }
    }

    private companion object {
        val GC_CALLS: Set<String> = setOf(
            "java.lang.System.gc",
            "java.lang.System.runFinalization",
            "java.lang.Runtime.gc",
            "java.lang.Runtime.runFinalization",
        )
    }
}
