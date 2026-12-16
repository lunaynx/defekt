package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.calleeSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.directOverriddenFunctionsSafe
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Although the scope functions are a way of making the code more concise, avoid overusing them: it can decrease
 * your code readability and lead to errors. Avoid nesting scope functions and be careful when chaining them:
 * it's easy to get confused about the current context object and the value of this or it.
 *
 * [Reference](https://kotlinlang.org/docs/scope-functions.html)
 *
 * <noncompliant>
 * // Try to figure out, what changed, without knowing the details
 * first.apply {
 *     second.apply {
 *         b = a
 *         c = b
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * // 'a' is a property of current class
 * // 'b' is a property of class 'first'
 * // 'c' is a property of class 'second'
 * first.b = this.a
 * second.c = first.b
 * </compliant>
 */
class NestedScopeFunctions(config: Config) :
    Rule(
        config,
        "Over-using scope functions makes code confusing, hard to read and bug prone.",
    ) {

    @Configuration("The maximum allowed depth for nested scope functions.")
    private val allowedDepth: Int by config(defaultValue = 1)

    @Configuration(
        "Set of scope function names which add complexity. " +
            "Function names have to be fully qualified. For example 'kotlin.apply'.",
    )
    private val functions: List<FirFunctionMatcher> by config(DEFAULT_FUNCTIONS) {
        it.toSet().map(FirFunctionMatcher::fromFunctionSignature)
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        namedFunction.accept(FunctionDepthVisitor())
    }

    private fun reportScopeFunction(call: FirFunctionCall, depth: Int) {
        val message = "The scope function '${call.calleeReference.name.asString()}' is nested too deeply ('$depth'). " +
            "The maximum allowed depth is set to '$allowedDepth'."
        val callNode = callNodeOf(call)
        if (callNode != null) {
            report(callNode, message)
        } else {
            report(call, message)
        }
    }

    private fun callNodeOf(call: FirFunctionCall): LighterASTNode? {
        val tree = lightTree ?: return null
        val node = call.source?.lighterASTNode ?: return null
        if (node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
            return tree.children(node).lastOrNull { it.tokenType == KtNodeTypes.CALL_EXPRESSION }
        }
        return node
    }

    private companion object {
        val DEFAULT_FUNCTIONS = listOf(
            "kotlin.apply",
            "kotlin.run",
            "kotlin.with",
            "kotlin.let",
            "kotlin.also",
        )
    }

    private inner class FunctionDepthVisitor : FirVisitorVoid() {
        private var depth = 0

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            if (functionCall.isScopeFunction()) {
                // receivers are evaluated before entering the scope function body
                val receivers = listOfNotNull(
                    functionCall.explicitReceiver,
                    functionCall.dispatchReceiver,
                    functionCall.extensionReceiver,
                ).distinct()
                receivers.forEach { it.accept(this) }
                functionCall.contextArguments.forEach { it.accept(this) }
                functionCall.annotations.forEach { it.accept(this) }

                depth++
                try {
                    if (depth > allowedDepth) {
                        reportScopeFunction(functionCall, depth)
                    }
                    functionCall.argumentList.accept(this)
                } finally {
                    depth--
                }
            } else {
                super.visitFunctionCall(functionCall)
            }
        }

        private fun FirFunctionCall.isScopeFunction(): Boolean {
            val symbol = calleeSymbol() ?: return false
            if (symbol.matchesScopeFunction()) return true
            if (symbol is FirNamedFunctionSymbol) {
                return symbol.allOverriddenFunctions().any { it.matchesScopeFunction() }
            }
            return false
        }

        private fun FirNamedFunctionSymbol.allOverriddenFunctions(): List<FirNamedFunctionSymbol> {
            val visited = mutableSetOf<FirNamedFunctionSymbol>()
            val queue = ArrayDeque<FirNamedFunctionSymbol>()
            queue.addLast(this)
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

        private fun FirCallableSymbol<*>.matchesScopeFunction(): Boolean =
            functions.any { it.match(this, session) }
    }
}
