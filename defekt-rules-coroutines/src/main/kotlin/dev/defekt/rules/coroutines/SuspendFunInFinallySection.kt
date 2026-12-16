package dev.defekt.rules.coroutines

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isCallTo
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirImplicitInvokeCall
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Report usage of suspending functions within a `finally` section that are not enclosed in a non-cancellable context.
 * Without a non-cancellable context, these functions will not execute if the parent coroutine is cancelled.
 *
 * <noncompliant>
 * launch {
 *     try {
 *         suspendingWork()
 *     } finally {
 *         suspendingCleanup()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * launch {
 *     try {
 *         suspendingWork()
 *     } finally {
 *         withContext(NonCancellable) { suspendingCleanup() }
 *     }
 * }
 * </compliant>
 */
class SuspendFunInFinallySection(config: Config) :
    Rule(
        config,
        "Suspend functions should not be called from a 'finally' section without using 'NonCancellable' " +
            "context as they won't execute if parent coroutine scope is cancelled.",
    ) {

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        tryExpression.finallyBlock?.let(::inspectFinallyBlock)
        visitElement(tryExpression)
    }

    private fun inspectFinallyBlock(finallyBlock: FirBlock) {
        val enclosingCalls = ArrayDeque<FirFunctionCall>()
        finallyBlock.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitImplicitInvokeCall(implicitInvokeCall: FirImplicitInvokeCall) {
                    visitFunctionCall(implicitInvokeCall)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    enclosingCalls.addLast(functionCall)
                    if (shouldReport(functionCall, enclosingCalls)) {
                        reportCallee(functionCall)
                    }
                    visitElement(functionCall)
                    val _ = enclosingCalls.removeLast()
                }
            },
        )
    }

    private fun shouldReport(call: FirFunctionCall, enclosingCalls: ArrayDeque<FirFunctionCall>): Boolean {
        val callee = call.calleeSymbol() as? FirFunctionSymbol<*> ?: return false
        if (!callee.isSuspend) return false

        val withContextCall = enclosingCalls.asReversed().firstOrNull { it.isCallTo(WITH_CONTEXT_FQ_NAME) }
            ?: return true
        val firstArgument = withContextCall.argumentListExpressions().firstOrNull() ?: return true
        return firstArgument.resolvedType.fullyExpandedType(session).fqName != NON_CANCELLABLE_FQ_NAME
    }

    private fun reportCallee(call: FirFunctionCall) {
        val source = if (call is FirImplicitInvokeCall) {
            call.explicitReceiver?.source?.takeIf { it.kind is KtRealSourceElementKind }
                ?: call.calleeReference.source
        } else {
            call.calleeReference.source
        }
        if (source != null) {
            report(source, description)
        } else {
            report(call, description)
        }
    }

    companion object {
        private const val WITH_CONTEXT_FQ_NAME = "kotlinx.coroutines.withContext"
        private const val NON_CANCELLABLE_FQ_NAME = "kotlinx.coroutines.NonCancellable"
    }
}
