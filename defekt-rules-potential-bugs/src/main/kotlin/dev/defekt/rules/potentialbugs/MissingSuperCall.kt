package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.directOverriddenFunctionsSafe
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName

/**
 * This rule checks whether overriding methods invoke the super method when the super method has a specific annotation.
 *
 * <noncompliant>
 * open class ParentClass {
 *     @@CallSuper
 *     open fun someMethod(arg: Int) {
 *     }
 * }
 * class MyClass : ParentClass() {
 *     override fun someMethod(arg: Int) {
 *         doSomething()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * open class ParentClass {
 *     @@CallSuper
 *     open fun someMethod(arg: Int) {
 *     }
 * }
 * class MyClass : ParentClass() {
 *     override fun someMethod(arg: Int) {
 *         super.someMethod(arg)
 *         doSomething()
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class MissingSuperCall(config: Config) :
    Rule(
        config,
        "Overriding method is missing a call to overridden super method.",
    ) {

    @Configuration("Annotations to require that overriding methods invoke the super method")
    private val mustInvokeSuperAnnotations: List<FqName> by config(
        listOf(
            "androidx.annotation.CallSuper",
            "javax.annotation.OverridingMethodsMustInvokeSuper",
        ),
    ) { it.map(::FqName) }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (!namedFunction.isOverride) return

        val superFunctionId = allOverriddenFunctions(namedFunction.symbol).firstOrNull { overridden ->
            overridden.resolvedAnnotationsWithClassIds.any { annotation ->
                annotation.toAnnotationClassIdSafe(session)?.asSingleFqName() in mustInvokeSuperAnnotations
            }
        }?.callableId ?: return

        if (!hasSuperCall(namedFunction, superFunctionId)) {
            report(namedFunction, "Overriding method is missing a call to overridden super method.")
        }
    }

    private fun hasSuperCall(function: FirNamedFunction, superFunctionId: CallableId): Boolean {
        val body = function.body ?: return false
        var found = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    if (found) return
                    if (functionCall.explicitReceiver != null) {
                        val calledSymbol = functionCall.calleeSymbol() as? FirNamedFunctionSymbol
                        if (calledSymbol != null && matchesSuperFunction(calledSymbol, superFunctionId)) {
                            found = true
                            return
                        }
                    }
                    super.visitFunctionCall(functionCall)
                }
            },
        )
        return found
    }

    private fun matchesSuperFunction(calledSymbol: FirNamedFunctionSymbol, superFunctionId: CallableId): Boolean =
        calledSymbol.callableId == superFunctionId ||
            allOverriddenFunctions(calledSymbol).any { it.callableId == superFunctionId }

    private fun allOverriddenFunctions(symbol: FirNamedFunctionSymbol): List<FirNamedFunctionSymbol> {
        val visited = linkedSetOf<FirNamedFunctionSymbol>()
        val queue = ArrayDeque<FirNamedFunctionSymbol>()
        queue.addLast(symbol)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (overridden in current.directOverriddenFunctionsSafe(fileContext.checkerContext)) {
                if (visited.add(overridden)) {
                    queue.addLast(overridden)
                }
            }
        }
        return visited.toList()
    }
}
