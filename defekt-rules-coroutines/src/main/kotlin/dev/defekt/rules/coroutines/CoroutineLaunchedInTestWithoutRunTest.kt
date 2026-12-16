package dev.defekt.rules.coroutines

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.hasBody
import dev.defekt.fir.utils.isCoroutineScope
import dev.defekt.fir.utils.isFlow
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.FirUserTypeRef
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Detect coroutine launches from `@Test` functions outside a `runTest` block.
 * Launching coroutines in tests without using `runTest` could potentially swallow exceptions,
 * altering test results or causing crashes on other unrelated tests.
 *
 * <noncompliant>
 * @@Test
 * fun `test that launches a coroutine`() {
 *     val scope = CoroutineScope(Dispatchers.Unconfined)
 *     scope.launch {
 *         suspendFunction()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * @@Test
 * fun `test that launches a coroutine`() = runTest {
 *     launch {
 *         suspendFunction()
 *     }
 * }
 * </compliant>
 */
class CoroutineLaunchedInTestWithoutRunTest(config: Config) :
    Rule(
        config,
        "Launching coroutines in tests without a `runTest` block could swallow exceptions. " +
            "You should use `runTest` to avoid altering test results.",
    ) {

    private val funCoroutineLaunchesTraverseHelper = FunCoroutineLaunchesTraverseHelper()

    override fun preVisit(root: FirFile) {
        funCoroutineLaunchesTraverseHelper.exploredFunctionsCache.clear()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        visitElement(namedFunction)
        if (!namedFunction.hasBody) return
        if (!namedFunction.hasTestAnnotation()) return
        if (namedFunction.runsInRunTestBlock()) return
        if (funCoroutineLaunchesTraverseHelper.isFunctionLaunchingCoroutines(namedFunction, session)) {
            report(namedFunction, MESSAGE)
        }
    }

    private fun FirNamedFunction.hasTestAnnotation(): Boolean =
        annotations.any { annotation ->
            val shortName = annotation.toAnnotationClassIdSafe(session)?.shortClassName?.asString()
                ?: (annotation.annotationTypeRef as? FirUserTypeRef)?.qualifier?.lastOrNull()?.name?.asString()
            shortName == TEST_ANNOTATION_NAME
        }

    private fun FirNamedFunction.runsInRunTestBlock(): Boolean {
        val singleStatement = body?.statements?.singleOrNull() ?: return false
        val call = when (singleStatement) {
            is FirReturnExpression -> singleStatement.result as? FirFunctionCall
            is FirFunctionCall -> singleStatement
            else -> null
        } ?: return false
        return call.calleeSymbol()?.callableId == RUN_TEST_CALLABLE_ID
    }

    companion object {
        private const val MESSAGE =
            "Launching coroutines in tests without a `runTest` block."

        private const val TEST_ANNOTATION_NAME = "Test"
        private val RUN_TEST_CALLABLE_ID = CallableId(FqName("kotlinx.coroutines.test"), Name.identifier("runTest"))
    }
}

/**
 * Traverses call graphs starting from a [FirNamedFunction] to determine whether any reachable function launches a
 * coroutine, caching explored function states across lookups.
 */
class FunCoroutineLaunchesTraverseHelper {
    val exploredFunctionsCache: MutableMap<FirNamedFunction, Boolean> = mutableMapOf()

    /**
     * Returns `true` if [initialFunction] or any transitively called source function launches a coroutine in [session].
     */
    fun isFunctionLaunchingCoroutines(initialFunction: FirNamedFunction, session: FirSession): Boolean {
        val traversedFunctions = mutableSetOf<FirNamedFunction>()

        fun checkFunctionAndSaveToCache(function: FirNamedFunction, parents: List<FirNamedFunction> = emptyList()) {
            val isLaunching = function.isLaunchingCoroutine(session)
            val _ = exploredFunctionsCache.putIfAbsent(function, isLaunching)

            if (isLaunching) {
                parents.forEach { exploredFunctionsCache[it] = true }
            }
        }

        fun getChildFunctionsOf(
            function: FirNamedFunction,
            parents: List<FirNamedFunction> = emptyList(),
        ): Set<FirNamedFunction> {
            val calledFunctions = mutableListOf<FirNamedFunction>()
            function.body?.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        element.acceptChildren(this)
                    }

                    override fun visitFunctionCall(functionCall: FirFunctionCall) {
                        val targetSymbol = functionCall.calleeSymbol() as? FirNamedFunctionSymbol
                        if (targetSymbol != null) {
                            // read-only inspection of source callee body for transitive launch detection
                            @OptIn(SymbolInternals::class)
                            val targetFir = targetSymbol.fir
                            if (targetFir.hasBody) {
                                val _ = calledFunctions.add(targetFir)
                            }
                        }
                        visitElement(functionCall)
                    }
                },
            )

            calledFunctions.forEach { target ->
                val _ = traversedFunctions.add(target)
                if (exploredFunctionsCache.containsKey(target)) return@forEach

                checkFunctionAndSaveToCache(target, parents)

                getChildFunctionsOf(target, parents + target).forEach { childFunction ->
                    checkFunctionAndSaveToCache(childFunction, parents)
                }
            }

            return traversedFunctions
        }

        val _ = traversedFunctions.add(initialFunction)
        checkFunctionAndSaveToCache(initialFunction)
        val _ = getChildFunctionsOf(initialFunction, listOf(initialFunction))

        return traversedFunctions.any { exploredFunctionsCache[it] == true }
    }

    private fun FirNamedFunction.isLaunchingCoroutine(session: FirSession): Boolean {
        val body = body ?: return false
        var launching = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!launching) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    val receiverType = functionCall.explicitReceiver?.resolvedType
                    val calleeName = functionCall.calleeReference.name.asString()
                    if (receiverType != null &&
                        ((receiverType.isCoroutineScope(session) && calleeName in LAUNCH_FUNCTIONS) ||
                            (receiverType.isFlow(session) && calleeName == "launchIn"))
                    ) {
                        launching = true
                    }
                    visitElement(functionCall)
                }
            },
        )
        return launching
    }

    companion object {
        private val LAUNCH_FUNCTIONS = setOf("launch", "async")
    }
}
