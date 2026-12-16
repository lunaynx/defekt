package dev.defekt.rules.coroutines

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.hasBody
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.modifierList
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirImplicitInvokeCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/*
 * Based on code from Kotlin project:
 * https://github.com/JetBrains/kotlin/blob/v1.3.61/idea/src/org/jetbrains/kotlin/idea/inspections/RedundantSuspendModifierInspection.kt
 */

/**
 * `suspend` modifier should only be used where needed, otherwise the function can only be used from other suspending
 * functions. This needlessly restricts use of the function and should be avoided by removing the `suspend` modifier
 * where it's not needed.
 *
 * <noncompliant>
 * suspend fun normalFunction() {
 *     println("string")
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun normalFunction() {
 *     println("string")
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class RedundantSuspendModifier(config: Config) :
    Rule(
        config,
        "The `suspend` modifier is only needed for functions that contain suspending calls.",
    ) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        visitElement(namedFunction)
        if (!namedFunction.isSuspend) return
        if (!namedFunction.hasBody) return
        if (namedFunction.isOverride || namedFunction.isActual || namedFunction.isOpen || namedFunction.isAbstract) {
            return
        }

        if (!hasSuspendCalls(namedFunction.body)) {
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

    private fun hasSuspendCalls(body: FirElement?): Boolean {
        if (body == null) return false
        var found = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitImplicitInvokeCall(implicitInvokeCall: FirImplicitInvokeCall) {
                    visitFunctionCall(implicitInvokeCall)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    val callee = functionCall.calleeSymbol()
                    if (callee is FirFunctionSymbol<*> && callee.isSuspend) {
                        found = true
                    }
                    visitElement(functionCall)
                }

                override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                    if (propertyAccessExpression.resolvedCallableSymbol()?.callableId == COROUTINE_CONTEXT_CALLABLE_ID) {
                        found = true
                    }
                    visitElement(propertyAccessExpression)
                }
            },
        )
        return found
    }

    companion object {
        private const val MESSAGE = "Function has redundant `suspend` modifier."
        private val COROUTINE_CONTEXT_CALLABLE_ID = CallableId(
            packageName = FqName("kotlin.coroutines"),
            callableName = Name.identifier("coroutineContext"),
        )
    }
}
