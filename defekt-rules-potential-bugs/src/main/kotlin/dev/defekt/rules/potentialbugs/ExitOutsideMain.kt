package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isMainFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

/**
 * Reports the usage of `System.exit()`, `Runtime.exit()`, `Runtime.halt()` and Kotlin's `exitProcess()`
 * when used outside the `main` function.
 * This makes code more difficult to test, causes unexpected behaviour on Android, and is a poor way to signal a
 * failure in the program. In almost all cases it is more appropriate to throw an exception.
 *
 * <noncompliant>
 * fun randomFunction() {
 *     val result = doWork()
 *     if (result == FAILURE) {
 *         exitProcess(2)
 *     } else {
 *         exitProcess(0)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun main() {
 *     val result = doWork()
 *     if (result == FAILURE) {
 *         exitProcess(2)
 *     } else {
 *         exitProcess(0)
 *     }
 * }
 * </compliant>
 */
class ExitOutsideMain(config: Config) :
    Rule(
        config,
        "Do not directly exit the process outside the `main` function. Throw an exception instead."
    ) {

    private val functionStack = ArrayDeque<FirNamedFunction>()

    override fun preVisit(root: FirFile) {
        functionStack.clear()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        functionStack.addLast(namedFunction)
        try {
            super.visitNamedFunction(namedFunction)
        } finally {
            val _ = functionStack.removeLast()
        }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionStack.lastOrNull()?.isMainFunction == true) return
        val fqName = functionCall.calleeSymbol()?.fqName() ?: return
        if (fqName in exitCalls) {
            report(functionCall, description)
        }
    }

    companion object {
        val exitCalls: Set<String> = setOf(
            "kotlin.system.exitProcess",
            "java.lang.System.exit",
            "java.lang.Runtime.exit",
            "java.lang.Runtime.halt",
        )
    }
}
