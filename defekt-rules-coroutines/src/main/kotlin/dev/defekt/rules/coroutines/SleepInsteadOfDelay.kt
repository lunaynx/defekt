package dev.defekt.rules.coroutines

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.fqName
import dev.defekt.fir.utils.isCallTo
import dev.defekt.fir.utils.isSuspendFunctionType
import dev.defekt.fir.utils.resolvedArgumentMapping
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.utils.isInline
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirCallableReferenceAccess
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * Report usages of `Thread.sleep` in suspending functions and coroutine blocks. A thread can
 * contain multiple coroutines at one time due to coroutines' lightweight nature, so if one
 * coroutine invokes `Thread.sleep`, it could potentially halt the execution of unrelated coroutines
 * and cause unpredictable behavior.
 *
 * <noncompliant>
 * suspend fun foo() {
 *     Thread.sleep(1_000L)
 * }
 * </noncompliant>
 *
 * <compliant>
 * suspend fun foo() {
 *     delay(1_000L)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class SleepInsteadOfDelay(config: Config) :
    Rule(
        config,
        "Usage of `Thread.sleep()` in coroutines can potentially halt multiple coroutines at once.",
    ) {

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        element.acceptChildren(this)
        val _ = parentStack.removeLast()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.isCallTo(THREAD_SLEEP_FQ_NAME) && isInSuspendContext(parentStack.lastIndex)) {
            report(functionCall, SUSPEND_FUN_MESSAGE)
        }
        visitElement(functionCall)
    }

    override fun visitCallableReferenceAccess(callableReferenceAccess: FirCallableReferenceAccess) {
        val targetFqName = callableReferenceAccess.calleeReference.toResolvedCallableSymbol()?.fqName()
        if (targetFqName == THREAD_SLEEP_FQ_NAME && isCallableRefInvokedInSuspendContext(callableReferenceAccess)) {
            report(callableReferenceAccess, SUSPEND_FUN_MESSAGE)
        }
        visitElement(callableReferenceAccess)
    }

    private fun isCallableRefInvokedInSuspendContext(callableRef: FirCallableReferenceAccess): Boolean {
        val (enclosingCallIndex, call, param) = findEnclosingArgumentCall(callableRef, parentStack.lastIndex)
            ?: return false
        val calleeSymbol = call.calleeSymbol() as? FirFunctionSymbol<*> ?: return false
        val isInlinedArg = calleeSymbol.isInline && !param.isNoinline && !param.isCrossinline
        return if (isInlinedArg) {
            isInSuspendContext(enclosingCallIndex - 1)
        } else {
            param.returnTypeRef.coneTypeOrNull?.isSuspendFunctionType(session) == true
        }
    }

    private fun isInSuspendContext(startIndex: Int): Boolean {
        var index = startIndex
        while (index >= 0) {
            when (val element = parentStack[index]) {
                is FirNamedFunction -> return element.isSuspend
                is FirAnonymousFunction -> {
                    val isSuspendLambda = element.isSuspend ||
                        element.typeRef.coneTypeOrNull?.isSuspendFunctionType(session) == true
                    if (isSuspendLambda) return true

                    // check if this lambda is passed directly as an inline parameter of an enclosing call
                    val anonExprIndex = index - 1
                    val anonExpr = if (anonExprIndex >= 0) {
                        parentStack[anonExprIndex] as? FirAnonymousFunctionExpression
                    } else {
                        null
                    }
                    if (anonExpr != null) {
                        val enclosing = findEnclosingArgumentCall(anonExpr, anonExprIndex - 1)
                        if (enclosing != null) {
                            val (callIndex, call, param) = enclosing
                            val calleeSymbol = call.calleeSymbol() as? FirFunctionSymbol<*>
                            val isInlinedArg = calleeSymbol?.isInline == true &&
                                !param.isNoinline &&
                                !param.isCrossinline
                            if (isInlinedArg) {
                                index = callIndex - 1
                                continue
                            }
                            return param.returnTypeRef.coneTypeOrNull?.isSuspendFunctionType(session) == true
                        }
                    }
                    return false
                }
            }
            index--
        }
        return false
    }

    private fun findEnclosingArgumentCall(
        expression: FirExpression,
        fromIndex: Int,
    ): Triple<Int, FirFunctionCall, FirValueParameter>? {
        var current: FirExpression = expression
        var index = fromIndex
        while (index >= 0) {
            when (val parent = parentStack[index]) {
                is FirNamedArgumentExpression, is FirWrappedArgumentExpression -> {
                    current = parent
                    index--
                }
                is FirFunctionCall -> {
                    val param = findMappedParameter(parent, current) ?: return null
                    return Triple(index, parent, param)
                }
                else -> {
                    // skip intermediate FirArgumentList containers
                    if (parent.javaClass.simpleName.contains("ArgumentList")) {
                        index--
                    } else {
                        return null
                    }
                }
            }
        }
        return null
    }

    private fun findMappedParameter(call: FirFunctionCall, argument: FirExpression): FirValueParameter? {
        val mapping = call.resolvedArgumentMapping()
        mapping[argument]?.let { return it }
        return mapping.entries.firstOrNull { (argExpr, _) ->
            argExpr === argument ||
                (argExpr is FirWrappedArgumentExpression && argExpr.expression === argument)
        }?.value
    }

    companion object {
        private const val THREAD_SLEEP_FQ_NAME = "java.lang.Thread.sleep"
        private const val SUSPEND_FUN_MESSAGE =
            "This use of Thread.sleep() inside a suspend function should be replaced by delay()."
    }
}
