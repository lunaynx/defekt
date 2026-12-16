package dev.defekt.rules.complexity

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.FirFunctionMatcher.Companion.fromFunctionSignature
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.resolvedArgumentMapping
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.utils.isJava
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirSpreadArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol

/**
 * Reports function invocations which have more arguments than a certain threshold and are all not named. Calls with
 * too many arguments are more difficult to understand so a named arguments help.
 *
 * <noncompliant>
 * fun sum(a: Int, b: Int, c: Int, d: Int) {
 * }
 * sum(1, 2, 3, 4)
 * </noncompliant>
 *
 * <compliant>
 * fun sum(a: Int, b: Int, c: Int, d: Int) {
 * }
 * sum(a = 1, b = 2, c = 3, d = 4)
 * </compliant>
 */
class NamedArguments(config: Config) :
    Rule(
        config,
        "Named arguments are required for function calls with many arguments.",
    ) {

    @Configuration("The allowed number of arguments for a function.")
    private val allowedArguments: Int by config(defaultValue = 3)

    @Configuration(
        "List of fully qualified method signatures where this rule is ignored. " +
            "Methods can be defined without full signatures (i.e. `java.time.LocalDate.now`), which will report " +
            "calls of all methods with this name or with the full signature " +
            "(i.e. `java.time.LocalDate(java.time.Clock)`), which reports only calls" +
            "with the specific signature given. If you want to add an extension function like " +
            "`fun String.hello(a: Int)` you should add the receiver parameter as the first parameter like this: " +
            "`hello(kotlin.String, kotlin.Int)`. To add constructor calls you need to define them with `<init>`, " +
            "for example `java.util.Date.<init>`. To add calls involving type parameters, omit them, for example " +
            "`fun hello(args: Array<Any>)` is referred to as simply `hello(kotlin.Array)`. To add calls " +
            "involving varargs, for example `fun hello(vararg args: String)`, you need to define it like " +
            "`hello(vararg String)`. To add methods from the companion object reference the companion class, for " +
            "example with `TestClass.Companion.hello()`, even if it is marked `@JvmStatic`.",
    )
    private val ignoreMethods: List<ForbiddenMethod> by config(
        valuesWithReason(),
    ) { list ->
        list.map { ForbiddenMethod(fromFunctionSignature(it.value), it.reason) }
    }

    @Configuration("ignores when argument values are the same as the parameter names")
    private val ignoreArgumentsMatchingNames: Boolean by config(defaultValue = false)

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        val flattenedArgs = collectValueArguments(functionCall)
        if (flattenedArgs.size > allowedArguments && canNameArguments(functionCall, flattenedArgs)) {
            val message = "This function call has ${flattenedArgs.size} arguments. To call a function with more " +
                "than $allowedArguments arguments you should set the name of each argument."
            report(Finding(Entity.from(functionCall, fileContext), message))
        } else {
            super.visitFunctionCall(functionCall)
        }
    }

    private fun collectValueArguments(call: FirFunctionCall): List<FlattenedArg> {
        val mapping = call.resolvedArgumentMapping()
        val result = mutableListOf<FlattenedArg>()
        for (arg in call.argumentListExpressions()) {
            val parameter = mapping[arg]
            when (arg) {
                is FirVarargArgumentsExpression -> {
                    for (subArg in arg.arguments) {
                        if (isTrailingLambda(subArg)) continue
                        val isSpread = subArg is FirSpreadArgumentExpression
                        val valueExpr = if (subArg is FirSpreadArgumentExpression) subArg.expression else subArg
                        val _ = result.add(
                            FlattenedArg(
                                expression = valueExpr,
                                parameter = parameter,
                                isNamed = false,
                                isSpread = isSpread,
                            ),
                        )
                    }
                }

                is FirNamedArgumentExpression -> {
                    val inner = arg.expression
                    val isSpread = inner is FirSpreadArgumentExpression || arg.isSpread
                    val valueExpr = if (inner is FirSpreadArgumentExpression) inner.expression else inner
                    val _ = result.add(
                        FlattenedArg(
                            expression = valueExpr,
                            parameter = parameter,
                            isNamed = true,
                            isSpread = isSpread,
                        ),
                    )
                }

                is FirSpreadArgumentExpression -> {
                    val _ = result.add(
                        FlattenedArg(
                            expression = arg.expression,
                            parameter = parameter,
                            isNamed = false,
                            isSpread = true,
                        ),
                    )
                }

                else -> {
                    if (isTrailingLambda(arg)) continue
                    val _ = result.add(
                        FlattenedArg(
                            expression = arg,
                            parameter = parameter,
                            isNamed = isNamedInLightTree(arg),
                            isSpread = false,
                        ),
                    )
                }
            }
        }
        return result
    }

    private fun isNamedInLightTree(arg: FirExpression): Boolean {
        val tree = lightTree ?: return false
        var node = arg.source?.lighterASTNode ?: return false
        while (true) {
            if (node.tokenType == KtNodeTypes.VALUE_ARGUMENT) {
                return tree.firstChildOfType(node, KtNodeTypes.VALUE_ARGUMENT_NAME) != null
            }
            if (node.tokenType == KtNodeTypes.VALUE_ARGUMENT_LIST || node.tokenType == KtNodeTypes.CALL_EXPRESSION) {
                return false
            }
            node = tree.parent(node) ?: return false
        }
    }

    private fun isTrailingLambda(arg: FirExpression): Boolean {
        if (arg !is FirAnonymousFunctionExpression) return false
        val tree = lightTree ?: return false
        var node = arg.source?.lighterASTNode ?: return false
        repeat(3) {
            val parent = tree.parent(node) ?: return false
            if (parent.tokenType == KtNodeTypes.LAMBDA_ARGUMENT) return true
            if (parent.tokenType == KtNodeTypes.VALUE_ARGUMENT) return false
            node = parent
        }
        return false
    }

    private fun canNameArguments(call: FirFunctionCall, flattenedArgs: List<FlattenedArg>): Boolean {
        val symbol = call.calleeSymbol() as? FirFunctionSymbol<*> ?: return false
        if (ignoreMethods.any { it.value.match(symbol, session) }) return false
        if (!symbol.hasStableParameterNames()) return false

        val unnamedArguments = flattenedArgs.mapNotNull { arg ->
            if (arg.isNamed) return@mapNotNull null
            val parameter = arg.parameter ?: return@mapNotNull null
            val argText = lightTree?.sourceTextOf(arg.expression)?.trim()
            if (ignoreArgumentsMatchingNames && parameter.name.asString() == argText) {
                null
            } else {
                arg to parameter
            }
        }

        return unnamedArguments.isNotEmpty() &&
            unnamedArguments.count { (arg, _) -> arg.isSpread } <= 1 &&
            unnamedArguments.all { (arg, parameter) -> arg.isSpread || !parameter.isVararg }
    }

    // inspects declaration origin and java status read-only to check whether parameter names are stable
    @OptIn(SymbolInternals::class)
    private fun FirFunctionSymbol<*>.hasStableParameterNames(): Boolean =
        !fir.isJava &&
            origin !is FirDeclarationOrigin.Java &&
            origin !is FirDeclarationOrigin.Enhancement &&
            origin !is FirDeclarationOrigin.SamConstructor &&
            origin !is FirDeclarationOrigin.DynamicScope

    private data class FlattenedArg(
        val expression: FirExpression,
        val parameter: FirValueParameter?,
        val isNamed: Boolean,
        val isSpread: Boolean,
    )

    internal data class ForbiddenMethod(val value: FirFunctionMatcher, val reason: String?)
}
