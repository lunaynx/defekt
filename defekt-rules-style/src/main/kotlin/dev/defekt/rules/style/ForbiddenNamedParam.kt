package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.FirFunctionMatcher.Companion.fromFunctionSignature
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.rules.style.ForbiddenMethodCall.ForbiddenMethod
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.analysis.checkers.directOverriddenSymbolsSafe
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.unwrapFakeOverridesOrDelegated

/**
 * Reports all usages of method, or constructor calls for which using named parameters are forbidden.
 * This rule can be useful for some method/constructor where using the parameter
 * name doesn't give add any value to it and only makes the code more verbose
 *
 * This rule allows to set a list of forbidden [methods] or constructors. These can be used to
 * discourage the use named parameters.
 *
 * <noncompliant>
 * fun foo() {
 *     // `id =` here adds no value
 *     painterResource(id = R.drawable.ic_close)
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     painterResource(R.drawable.ic_close)
 * }
 * </compliant>
 */
class ForbiddenNamedParam(config: Config) :
    Rule(
        config,
        "Mark the methods/constructors where using named param is forbidden.",
    ) {

    @Configuration(
        "List of fully qualified method signatures for which are named param is forbidden. " +
            "Methods can be defined without full signature (i.e. `java.time.LocalDate.now`) which will report " +
            "calls of all methods with this name or with full signature " +
            "(i.e. `java.time.LocalDate(java.time.Clock)`) which would report only call " +
            "with this concrete signature. If you want to add an extension function like " +
            "`fun String.hello(a: Int)` you should add the receiver parameter as the first parameter like this: " +
            "`hello(kotlin.String, kotlin.Int)`. To add constructor calls you need to define them with `<init>`, " +
            "for example `java.util.Date.<init>`. To add calls involving type parameters, omit them, for example " +
            "`fun hello(args: Array<Any>)` is referred to as simply `hello(kotlin.Array)`. To add calls " +
            "involving varargs for example `fun hello(vararg args: String)` you need to define it like " +
            "`hello(vararg String)`. To add methods from the companion object reference the Companion class, for " +
            "example as `TestClass.Companion.hello()` (even if it is marked `@JvmStatic`).",
    )
    private val methods: List<ForbiddenMethod> by config(
        valuesWithReason(),
    ) { list ->
        list.filter { it.value.isNotBlank() }.map { ForbiddenMethod(fromFunctionSignature(it.value), it.reason) }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        if (functionCall.source?.kind !is KtRealSourceElementKind) return
        if (!hasAnyNamedArgument(functionCall)) return

        val symbol = functionCall.calleeSymbol() ?: return
        val candidates = collectAllSymbols(symbol)
        val matchingMethod = candidates.firstNotNullOfOrNull { candidate ->
            methods.find { it.value.match(candidate, session) }
        } ?: return

        val message = if (matchingMethod.reason != null) {
            "The method `${matchingMethod.value}` has been forbidden from using named " +
                "param: ${matchingMethod.reason}"
        } else {
            "The method `${matchingMethod.value}` has been forbidden from using named " +
                "param in the detekt config."
        }
        val entity = selectorCallNode(functionCall)?.let { Entity.from(it, fileContext) }
            ?: Entity.from(functionCall, fileContext)
        report(Finding(entity, message))
    }

    private fun hasAnyNamedArgument(functionCall: FirFunctionCall): Boolean {
        if (functionCall.arguments.any(::hasNamedArgument)) return true
        val tree = lightTree ?: return false
        val callNode = selectorCallNode(functionCall) ?: functionCall.source?.lighterASTNode ?: return false
        val argList = tree.firstChildOfType(callNode, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return false
        return tree.childrenOfType(argList, KtNodeTypes.VALUE_ARGUMENT).any { arg ->
            tree.firstChildOfType(arg, KtNodeTypes.VALUE_ARGUMENT_NAME) != null
        }
    }

    private fun selectorCallNode(functionCall: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = functionCall.source?.lighterASTNode ?: return null
        return when (node.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION,
            KtNodeTypes.SAFE_ACCESS_EXPRESSION,
            -> tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
            else -> null
        }
    }

    private fun hasNamedArgument(expression: FirExpression): Boolean =
        when (expression) {
            is FirNamedArgumentExpression -> true
            is FirVarargArgumentsExpression -> expression.arguments.any(::hasNamedArgument)
            else -> false
        }

    private fun collectAllSymbols(root: FirCallableSymbol<*>): List<FirCallableSymbol<*>> {
        val visited = LinkedHashSet<FirCallableSymbol<*>>()
        val queue = ArrayDeque<FirCallableSymbol<*>>()
        fun enqueue(symbol: FirCallableSymbol<*>) {
            if (visited.add(symbol)) {
                queue.addLast(symbol)
            }
        }
        enqueue(root)
        enqueue(root.unwrapFakeOverridesOrDelegated())
        with(fileContext.checkerContext) {
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val unwrapped = current.unwrapFakeOverridesOrDelegated()
                enqueue(unwrapped)
                for (overridden in current.directOverriddenSymbolsSafe()) {
                    enqueue(overridden)
                }
                if (unwrapped !== current) {
                    for (overridden in unwrapped.directOverriddenSymbolsSafe()) {
                        enqueue(overridden)
                    }
                }
            }
        }
        return visited.toList()
    }
}
