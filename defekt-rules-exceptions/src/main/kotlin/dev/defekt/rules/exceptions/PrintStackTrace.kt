package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isCallTo
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * This rule reports code that tries to print the stacktrace of an exception. Instead of simply printing a stacktrace
 * a better logging solution should be used.
 *
 * <noncompliant>
 * fun foo() {
 *     Thread.dumpStack()
 * }
 *
 * fun bar() {
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         e.printStackTrace()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * val LOGGER = Logger.getLogger()
 *
 * fun bar() {
 *     try {
 *         // ...
 *     } catch (e: IOException) {
 *         LOGGER.info(e)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class PrintStackTrace(config: Config) :
    Rule(config, "Do not print a stack trace. These debug statements should be removed or replaced with a logger.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        visitElement(functionCall)
        if (functionCall.isCallTo("java.lang.Thread.dumpStack")) {
            report(functionCall, description)
        }
    }

    override fun visitCatch(catch: FirCatch) {
        visitElement(catch)
        val catchParamSymbol = catch.parameter.symbol
        catch.block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    val receiver = when (val explicit = functionCall.explicitReceiver) {
                        is FirSmartCastExpression -> explicit.originalExpression
                        else -> explicit
                    }
                    val receiverSymbol = (receiver as? FirPropertyAccessExpression)?.resolvedCallableSymbol()
                    if (receiverSymbol == catchParamSymbol &&
                        functionCall.calleeReference.name.asString() == "printStackTrace"
                    ) {
                        report(receiver, description)
                    }
                    visitElement(functionCall)
                }
            },
        )
    }
}
