package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.resolvedArgumentMapping
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirSpreadArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.Name

/**
 * Reports usage of unnamed parameter. Passing parameters without name can cause issue when parameters order of same
 * type changes. And code gets error prone as it gets easy to mix up parameters of the same type.
 *
 * <noncompliant>
 * fun log(enabled: Boolean, shouldLog: Boolean) {
 *     if (shouldLog) println(enabled)
 * }
 * fun test() {
 *     log(false, true)
 * }
 *
 * // allowAdjacentDifferentTypeParams = false
 * fun logMsg(msg: String, shouldLog: Boolean) {
 *     if(shouldLog) println(msg)
 * }
 * fun test() {
 *     logMsg("test", true)
 * }
 *
 * // allowSingleParamUse = false and allowAdjacentDifferentTypeParams = false
 * fun logMsg(msg: String) {
 *     println(msg)
 * }
 * fun test() {
 *     logMsg("test")
 * }
 *
 * // ignoreArgumentsMatchingNames = false
 * fun test(enabled: Boolean, shouldLog: Boolean) {
 *     log(enabled, shouldLog)
 * }
 *
 * </noncompliant>
 *
 * <compliant>
 * fun log(enabled: Boolean, shouldLog: Boolean) {
 *     if (shouldLog) println(enabled)
 * }
 * fun test() {
 *     log(enabled = false, shouldLog = true)
 * }
 * // ignoreArgumentsMatchingNames = true
 * fun test(enabled: Boolean, shouldLog: Boolean) {
 *     log(enabled, shouldLog)
 * }
 *
 * // allowAdjacentDifferentTypeParams = true
 * fun logMsg(msg: String, shouldLog: Boolean) {
 *     if(shouldLog) println(msg)
 * }
 * fun test() {
 *     logMsg("test", true)
 * }
 *
 * // allowSingleParamUse = true
 * fun logMsg(msg: String) {
 *     println(msg)
 * }
 * fun test() {
 *     logMsg("test")
 * }
 * </compliant>
 */
class UnnamedParameterUse(config: Config) :
    Rule(
        config,
        "Passing no named parameters can cause issue when parameters order change",
    ) {

    @Configuration("Allow adjacent unnamed params when type of parameters can not be assigned to each other")
    val allowAdjacentDifferentTypeParams: Boolean by config(true)

    @Configuration("Allow single unnamed parameter use")
    val allowSingleParamUse: Boolean by config(true)

    @Configuration("ignores when argument values are the same as the parameter names")
    private val ignoreArgumentsMatchingNames: Boolean by config(true)

    @Configuration(
        "List of function signatures which should be ignored by this rule. " +
            "Specifying fully-qualified function signature with name only (i.e. `kotlin.collections.maxOf`) will " +
            "ignore all function calls matching the name. Specifying fully-qualified function signature with " +
            "parameters (i.e. `kotlin.collections.maxOf(kotlin.Long, kotlin.Long)`) will ignore only " +
            "function calls matching the name and parameters exactly.",
    )
    private val ignoreFunctionCall: List<FirFunctionMatcher> by config(emptyList<String>()) {
        it.map(FirFunctionMatcher::fromFunctionSignature)
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.origin != FirFunctionCallOrigin.Regular) return
        if (functionCall.source?.kind != KtRealSourceElementKind) return

        val symbol = functionCall.calleeSymbol() as? FirFunctionSymbol<*> ?: return
        if (!symbol.resolvedStatus.hasStableParameterNames) return
        if (symbol.origin is FirDeclarationOrigin.Java || symbol.origin is FirDeclarationOrigin.Enhancement) return
        if (ignoreFunctionCall.any { it.match(symbol, session) }) return

        val arguments = collectArgumentEntries(functionCall)
        if (arguments.isEmpty()) return

        if (allowSingleParamUse && arguments.map { it.info }.distinct().size <= 1) return

        if (allowAdjacentDifferentTypeParams &&
            arguments.windowed(2).all(::isAdjacentUnnamedParamsAllowed)
        ) {
            return
        }

        val hasDisallowedUnnamed = arguments.any { entry ->
            if (ignoreArgumentsMatchingNames) {
                !(entry.info.isNamed || entry.info.isSameNamed)
            } else {
                !entry.info.isNamed
            }
        }
        if (hasDisallowedUnnamed) {
            val targetSource = functionCall.calleeReference.source ?: functionCall.source ?: return
            val targetText = lightTree?.textOf(targetSource.lighterASTNode) ?: functionCall.calleeReference.name.asString()
            report(
                targetSource,
                "Consider using named parameters in $targetText as they make usage of the function more safe.",
            )
        }
    }

    private fun collectArgumentEntries(functionCall: FirFunctionCall): List<ArgumentEntry> {
        val mapping = functionCall.resolvedArgumentMapping()
        if (mapping.isEmpty()) return emptyList()

        val result = mutableListOf<ArgumentEntry>()
        for ((rawArg, parameter) in mapping) {
            if (rawArg is FirAnonymousFunctionExpression && rawArg.isTrailingLambda) {
                continue
            }
            if (rawArg is FirVarargArgumentsExpression) {
                for (varargItem in rawArg.arguments) {
                    val _ = result.add(buildEntry(varargItem, parameter.name, isVararg = true))
                }
            } else {
                val _ = result.add(buildEntry(rawArg, parameter.name, isVararg = parameter.isVararg))
            }
        }
        return result
    }

    private fun buildEntry(rawArg: FirExpression, paramName: Name, isVararg: Boolean): ArgumentEntry {
        val isNamed = rawArg is FirNamedArgumentExpression
        val expr = when (rawArg) {
            is FirNamedArgumentExpression -> rawArg.expression
            is FirSpreadArgumentExpression -> rawArg.expression
            else -> rawArg
        }
        val rawText = lightTree?.sourceTextOf(rawArg)
        val exprText = lightTree?.sourceTextOf(expr)
        return ArgumentEntry(
            rawText = rawText,
            expression = expr,
            info = ParamInfo(
                name = paramName,
                isNamed = isNamed,
                isVararg = isVararg,
                isSameNamed = paramName.asString() == exprText,
            ),
        )
    }

    private fun isAdjacentUnnamedParamsAllowed(pair: List<ArgumentEntry>): Boolean {
        val (first, second) = pair
        if (ignoreArgumentsMatchingNames && (first.info.isSameNamed || second.info.isSameNamed)) {
            return true
        }
        return (first.rawText != null && first.rawText == second.rawText) ||
            (first.info.isNamedOrVararg() || second.info.isNamedOrVararg()) ||
            !typeCanBeAssigned(first.expression, second.expression)
    }

    private fun typeCanBeAssigned(firstExpr: FirExpression, secondExpr: FirExpression): Boolean {
        val type1 = firstExpr.resolvedType
        val type2 = secondExpr.resolvedType
        return type1.isSubtypeOf(type2, session) || type2.isSubtypeOf(type1, session)
    }

    private data class ArgumentEntry(
        val rawText: String?,
        val expression: FirExpression,
        val info: ParamInfo,
    )

    private data class ParamInfo(
        val name: Name,
        val isNamed: Boolean,
        val isVararg: Boolean,
        val isSameNamed: Boolean,
    ) {
        fun isNamedOrVararg(): Boolean = isNamed || isVararg
    }
}
