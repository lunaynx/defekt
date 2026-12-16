package dev.defekt.rules.coroutines

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isCallTo
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.isSuspendFunctionType
import dev.defekt.fir.utils.resolvedArgumentMapping
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.utils.isInline
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirImplicitInvokeCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.constructClassLikeType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * `suspend` functions should not be called inside `runCatching`'s lambda block, because `runCatching` catches all the
 * `Exception`s. For Coroutines to work in all cases, developers should make sure to propagate `CancellationException`
 * exceptions. This means `CancellationException` should never be:
 * * caught and swallowed (even if logged)
 * * caught and propagated to external systems
 * * caught and shown to the user
 *
 * they must always be immediately rethrown in the same context.
 *
 * Using `runCatching` increases this risk of mis-handling cancellation. If you catch and don't rethrow all the
 * `CancellationException` immediately, your coroutines are not cancelled even if you cancel their `CoroutineScope`.
 *
 * This can very easily lead to:
 * * unexpected crashes
 * * extremely hard to diagnose bugs
 * * memory leaks
 * * performance issues
 * * battery drain
 *
 * See reference, [Kotlin doc](https://kotlinlang.org/docs/cancellation-and-timeouts.html#cancellation-is-cooperative).
 *
 * If your project wants to use `runCatching` and `Result` objects, it is recommended to write a `coRunCatching`
 * utility function which immediately re-throws `CancellationException`; and forbid `runCatching` and `suspend`
 * combinations by activating this rule.
 *
 * <noncompliant>
 * @@Throws(IllegalStateException::class)
 * suspend fun bar(delay: Long) {
 *     check(delay <= 1_000L)
 *     delay(delay)
 * }
 *
 * suspend fun foo() {
 *     runCatching {
 *         bar(1_000L)
 *     }
 * }
 *
 * suspend fun baz() {
 *     try {
 *         bar(1_000L)
 *     } catch (e: IllegalStateException) {
 *         // catches CancellationException implicitly, since IllegalStateException is a super-class. Should be explicit
 *     }
 * }
 *
 * suspend fun qux() {
 *     try {
 *         bar(1_000L)
 *     } catch (e: CancellationException) {
 *         doSomeWork() // potentially long-running bit of work before propagating the cancellation
 *         throw e
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * @@Throws(IllegalStateException::class)
 * suspend fun bar(delay: Long) {
 *     check(delay <= 1_000L)
 *     delay(delay)
 * }
 *
 * suspend fun foo() {
 *     try {
 *         bar(1_000L)
 *     } catch (e: CancellationException) {
 *         throw e // explicitly caught and immediately re-thrown
 *     } catch (e: IllegalStateException) {
 *         // handle error
 *     }
 * }
 *
 * // Alternate
 * @@Throws(IllegalStateException::class)
 * suspend fun foo() {
 *     bar(1_000L)
 * }
 *
 * // Alternative way of handling cancellation, to work around https://github.com/Kotlin/kotlinx.coroutines/issues/3658
 * try {
 *     bar(1_000L)
 * } catch (e: IllegalStateException) {
 *     if (e is CancellationException) currentCoroutineContext().ensureActive()
 *     // handle error
 * }
 * </compliant>
 */
class SuspendFunSwallowedCancellation(config: Config) :
    Rule(
        config,
        description = "`CancellationException` must be specially handled and re-thrown when working with exceptions " +
            "in a suspending context. This includes `runCatching` as well as regular try-catch blocks.",
    ) {

    private val functionStack = ArrayDeque<FirFunction>()

    override fun preVisit(root: FirFile) {
        functionStack.clear()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        functionStack.addLast(namedFunction)
        visitElement(namedFunction)
        val _ = functionStack.removeLast()
    }

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        functionStack.addLast(anonymousFunction)
        visitElement(anonymousFunction)
        val _ = functionStack.removeLast()
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.calleeSymbol()?.callableId == RUN_CATCHING_CALLABLE_ID &&
            hasSuspendCallsInInlineScope(functionCall, isRootRunCatching = true)
        ) {
            reportRunCatching(functionCall)
        }
        visitElement(functionCall)
    }

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        val enclosingFunction = functionStack.lastOrNull()
        if (enclosingFunction != null &&
            enclosingFunction.isSuspendFunction() &&
            hasSuspendCallsInInlineScope(tryExpression.tryBlock, isRootRunCatching = false)
        ) {
            checkCatchClauses(tryExpression)
        }
        visitElement(tryExpression)
    }

    private fun checkCatchClauses(tryExpression: FirTryExpression) {
        for (catch in tryExpression.catches) {
            if (catch.isCancellationExceptionOrSuperClass()) {
                // only analyze the first catch clause that can intercept CancellationException
                if (!catch.isImmediatelyRethrown() && !catch.isCheckedAndEnsureActiveCalled()) {
                    reportCatchClause(catch)
                }
                return
            }
        }
    }

    private fun FirFunction.isSuspendFunction(): Boolean =
        when (this) {
            is FirNamedFunction -> isSuspend
            is FirAnonymousFunction -> isSuspend || typeRef.coneTypeOrNull?.isSuspendFunctionType(session) == true
            else -> false
        }

    private fun hasSuspendCallsInInlineScope(root: FirElement, isRootRunCatching: Boolean): Boolean {
        var found = false

        val visitor = object : FirVisitorVoid() {
            override fun visitElement(element: FirElement) {
                if (!found) {
                    element.acceptChildren(this)
                }
            }

            override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                // declaring a local function does not execute its body
            }

            override fun visitAnonymousFunctionExpression(
                anonymousFunctionExpression: FirAnonymousFunctionExpression,
            ) {
                // lambdas not passed as inline call arguments are not executed in this scope
            }

            override fun visitImplicitInvokeCall(implicitInvokeCall: FirImplicitInvokeCall) {
                visitFunctionCall(implicitInvokeCall)
            }

            override fun visitFunctionCall(functionCall: FirFunctionCall) {
                if (found) return
                val isRoot = isRootRunCatching && functionCall === root
                val calleeSymbol = functionCall.calleeSymbol() as? FirFunctionSymbol<*>

                if (!isRoot) {
                    if (calleeSymbol?.callableId == RUN_CATCHING_CALLABLE_ID) {
                        // nested runCatching is analyzed independently
                        return
                    }
                    if (calleeSymbol?.isSuspend == true) {
                        found = true
                        return
                    }
                }

                // receiver expressions are evaluated eagerly in the current scope
                functionCall.explicitReceiver?.accept(this)
                if (found) return

                val isInlineCall = isRoot || calleeSymbol?.isInline == true
                val argMapping = functionCall.resolvedArgumentMapping()
                for (arg in functionCall.argumentList.arguments) {
                    if (found) return
                    val unwrappedArg = arg.unwrapArgumentExpression()
                    if (unwrappedArg is FirAnonymousFunctionExpression) {
                        val param = argMapping[arg] ?: argMapping[unwrappedArg]
                        val isInlinedLambda = isInlineCall &&
                            (isRoot || (param != null && !param.isCrossinline && !param.isNoinline))
                        if (isInlinedLambda) {
                            unwrappedArg.anonymousFunction.body?.accept(this)
                        }
                    } else {
                        arg.accept(this)
                    }
                }
            }

            override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                if (propertyAccessExpression.resolvedCallableSymbol()?.callableId == COROUTINE_CONTEXT_CALLABLE_ID) {
                    found = true
                    return
                }
                visitElement(propertyAccessExpression)
            }
        }

        root.accept(visitor)
        return found
    }

    private fun FirCatch.isCancellationExceptionOrSuperClass(): Boolean {
        val exceptionType = parameter.returnTypeRef.coneTypeOrNull ?: return false
        val cancellationType = resolveCancellationExceptionType() ?: return false
        return cancellationType.isSubtypeOf(exceptionType, session)
    }

    private fun resolveCancellationExceptionType(): ConeKotlinType? {
        for (classId in CANCELLATION_EXCEPTION_CLASS_IDS) {
            val symbol = session.symbolProvider.getClassLikeSymbolByClassId(classId)
            if (symbol != null) {
                return classId.constructClassLikeType(emptyArray(), isMarkedNullable = false)
                    .fullyExpandedType(session)
            }
        }
        return null
    }

    private fun FirCatch.isImmediatelyRethrown(): Boolean {
        val firstStatement = block.statements.firstOrNull() as? FirThrowExpression ?: return false
        val thrown = firstStatement.exception.unwrapSmartCast() as? FirPropertyAccessExpression ?: return false
        return thrown.resolvedCallableSymbol() == parameter.symbol
    }

    private fun FirCatch.isCheckedAndEnsureActiveCalled(): Boolean {
        val firstStatement = block.statements.firstOrNull() as? FirWhenExpression ?: return false
        if (!firstStatement.isIfExpression) return false

        val thenBranch = firstStatement.branches.firstOrNull() ?: return false
        val typeCheck = thenBranch.condition as? FirTypeOperatorCall ?: return false
        if (typeCheck.operation != FirOperation.IS) return false

        val lhs = typeCheck.argument.unwrapSmartCast() as? FirPropertyAccessExpression ?: return false
        if (lhs.resolvedCallableSymbol() != parameter.symbol) return false

        val checkedType = typeCheck.conversionTypeRef.coneTypeOrNull ?: return false
        val isCancellationCheck = checkedType.classId in CANCELLATION_EXCEPTION_CLASS_IDS ||
            checkedType.fullyExpandedType(session).classId in CANCELLATION_EXCEPTION_CLASS_IDS
        if (!isCancellationCheck) return false

        val thenCall = thenBranch.result.statements.singleOrNull() as? FirFunctionCall ?: return false
        val isEnsureActive = thenCall.isCallTo(ENSURE_ACTIVE_FQ_NAME) ||
            thenCall.calleeReference.name.asString() == "ensureActive"
        if (!isEnsureActive) return false

        val receiverCall = thenCall.explicitReceiver?.unwrapSmartCast() as? FirFunctionCall ?: return false
        return receiverCall.calleeReference.name.asString() == "currentCoroutineContext"
    }

    private fun FirExpression.unwrapSmartCast(): FirExpression =
        if (this is FirSmartCastExpression) originalExpression else this

    private fun FirExpression.unwrapArgumentExpression(): FirExpression {
        var current = this
        while (current is FirWrappedArgumentExpression) {
            current = current.expression
        }
        return current
    }

    private fun reportRunCatching(expression: FirFunctionCall) {
        val message = "The `runCatching` has suspend call inside. You should either use specific `try-catch` " +
            "only catching exception that you are expecting or rethrow the `CancellationException` if " +
            "already caught."
        val calleeSource = expression.calleeReference.source
        if (calleeSource != null) {
            report(calleeSource, message)
        } else {
            report(expression, message)
        }
    }

    private fun reportCatchClause(catch: FirCatch) {
        report(
            catch,
            "You should always catch and re-throw CancellationExceptions in" +
                " a try block from a suspending function. The exception should be re-thrown" +
                " immediately after catching it - it's intended to completely kill any" +
                " running jobs in your coroutine.",
        )
    }

    companion object {
        private val CANCELLATION_EXCEPTION_CLASS_IDS = setOf(
            ClassId.topLevel(FqName("kotlinx.coroutines.CancellationException")),
            ClassId.topLevel(FqName("java.util.concurrent.CancellationException")),
        )

        private val RUN_CATCHING_CALLABLE_ID = CallableId(
            packageName = FqName("kotlin"),
            callableName = Name.identifier("runCatching"),
        )

        private val COROUTINE_CONTEXT_CALLABLE_ID = CallableId(
            packageName = FqName("kotlin.coroutines"),
            callableName = Name.identifier("coroutineContext"),
        )

        private const val ENSURE_ACTIVE_FQ_NAME = "kotlinx.coroutines.ensureActive"
    }
}
