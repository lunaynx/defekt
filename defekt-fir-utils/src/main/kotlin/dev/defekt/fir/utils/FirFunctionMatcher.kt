package dev.defekt.fir.utils

import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertyAccessorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.arrayElementType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.Name

/**
 * Matches Kotlin functions and callable symbols against signature patterns such as:
 * - `name` or `pkg.Class.name` (matches any overload)
 * - `name(kotlin.String, kotlin.Int)` or `pkg.Class.name()` (matches exact parameter list)
 * - `name(kotlin.String): kotlin.Boolean` or `name(): kotlin.Unit` (also matches return type)
 * - `name(vararg kotlin.String)` and lambda types like `foo((Bar) -> Unit)` / `foo(Bar.() -> Unit)`.
 */
sealed class FirFunctionMatcher {

    /**
     * Returns `true` if [function] matches this signature pattern in [session].
     */
    abstract fun match(function: FirFunction, session: FirSession): Boolean

    /**
     * Returns `true` if [symbol] matches this signature pattern in [session].
     */
    abstract fun match(symbol: FirCallableSymbol<*>, session: FirSession): Boolean

    /**
     * Returns `true` if property accessor [symbol] belonging to [propertySymbol] matches this signature pattern.
     */
    abstract fun match(
        propertySymbol: FirPropertySymbol?,
        symbol: FirCallableSymbol<*>,
        session: FirSession,
    ): Boolean

    /**
     * Matches any function or callable whose simple name or fully qualified name equals [fullyQualifiedName].
     */
    data class NameOnly(val fullyQualifiedName: String) : FirFunctionMatcher() {

        override fun match(function: FirFunction, session: FirSession): Boolean {
            if (function is FirNamedFunction && function.name.asString() == fullyQualifiedName) {
                return true
            }
            return match(function.symbol, session)
        }

        override fun match(symbol: FirCallableSymbol<*>, session: FirSession): Boolean =
            matchesCallableName(symbol, fullyQualifiedName)

        override fun match(
            propertySymbol: FirPropertySymbol?,
            symbol: FirCallableSymbol<*>,
            session: FirSession,
        ): Boolean = if (propertySymbol != null) {
            getNameForGetterOrSetter(propertySymbol, symbol) == fullyQualifiedName
        } else {
            match(symbol, session)
        }

        override fun toString(): String = fullyQualifiedName
    }

    /**
     * Matches functions with exact [parameters] (including extension receiver as the first parameter) and an
     * optional [returnType].
     */
    data class WithParameters(
        val fullyQualifiedName: String,
        val parameters: List<String>,
        val returnType: String? = null,
    ) : FirFunctionMatcher() {

        override fun match(function: FirFunction, session: FirSession): Boolean {
            val nameMatches = (function is FirNamedFunction && function.name.asString() == fullyQualifiedName) ||
                matchesCallableName(function.symbol, fullyQualifiedName)
            if (!nameMatches) return false

            val encounteredParams = buildList {
                function.receiverParameter?.typeRef?.coneTypeOrNull?.let { add(it.toMatcherTypeString()) }
                for (param in function.valueParameters) {
                    val paramType = param.returnTypeRef.coneTypeOrNull
                    if (param.isVararg) {
                        val elementType = paramType?.arrayElementType() ?: paramType
                        add("vararg ${elementType?.toMatcherTypeString()}")
                    } else {
                        add(paramType?.toMatcherTypeString())
                    }
                }
            }
            if (encounteredParams != parameters) return false
            return matchesReturnType(function.returnTypeRef.coneTypeOrNull)
        }

        override fun match(symbol: FirCallableSymbol<*>, session: FirSession): Boolean {
            if (!matchesCallableName(symbol, fullyQualifiedName)) return false
            val functionSymbol = symbol as? FirFunctionSymbol<*> ?: return false
            val encounteredParams = buildList {
                functionSymbol.resolvedReceiverType?.let { add(it.toMatcherTypeString()) }
                for (param in functionSymbol.valueParameterSymbols) {
                    val paramType = param.resolvedReturnType
                    if (param.isVararg) {
                        val elementType = paramType.arrayElementType() ?: paramType
                        add("vararg ${elementType.toMatcherTypeString()}")
                    } else {
                        add(paramType.toMatcherTypeString())
                    }
                }
            }
            if (encounteredParams != parameters) return false
            return matchesReturnType(functionSymbol.resolvedReturnType)
        }

        override fun match(
            propertySymbol: FirPropertySymbol?,
            symbol: FirCallableSymbol<*>,
            session: FirSession,
        ): Boolean = if (propertySymbol != null) {
            getNameForGetterOrSetter(propertySymbol, symbol) == fullyQualifiedName &&
                (returnType == null || matchesReturnType(symbol.resolvedReturnType))
        } else {
            match(symbol, session)
        }

        private fun matchesReturnType(actualType: ConeKotlinType?): Boolean {
            val expected = returnType ?: return true
            val actual = actualType?.toMatcherTypeString() ?: return false
            return actual == expected
        }

        override fun toString(): String = buildString {
            append(fullyQualifiedName)
            append('(')
            append(parameters.joinToString())
            append(')')
            if (returnType != null) {
                append(": ")
                append(returnType)
            }
        }
    }

    companion object {

        /**
         * Parses a function signature string into a [FirFunctionMatcher].
         *
         * @throws IllegalStateException if [methodSignature] is malformed.
         */
        fun fromFunctionSignature(methodSignature: String): FirFunctionMatcher {
            val trimmed = methodSignature.trim()
            if (trimmed.isEmpty()) {
                throw IllegalStateException("$methodSignature doesn't match a method signature")
            }

            return runCatching {
                parseSignature(trimmed)
            }.getOrElse { ex ->
                throw IllegalStateException("$methodSignature doesn't match a method signature", ex)
            }
        }

        /**
         * Computes the synthetic JVM getter/setter FQN (for example `pkg.Foo.getBar`) for a Kotlin property accessor,
         * or returns the callable's FQN directly when available.
         */
        fun getNameForGetterOrSetter(propertySymbol: FirPropertySymbol, symbol: FirCallableSymbol<*>): String? {
            if (symbol !is FirPropertyAccessorSymbol) {
                return symbol.fqName()
            }
            val callableId = propertySymbol.callableId ?: return null
            val propertyName = callableId.callableName.asString()
            if (propertyName.isEmpty()) return null
            val capitalized = propertyName[0].uppercaseChar() + propertyName.substring(1)
            val prefix = if (symbol.isGetter) "get" else "set"
            return callableId.copy(Name.identifier("$prefix$capitalized")).asSingleFqName().asString()
        }
    }
}

private fun parseSignature(signature: String): FirFunctionMatcher {
    val openParenIndex = findSignatureOpenParen(signature)
    if (openParenIndex < 0) {
        val colonIndex = signature.indexOf(':')
        check(colonIndex < 0) { "Return type requires a parameter list" }
        val methodName = signature.replace("`", "").trim()
        check(methodName.isNotEmpty()) { "Empty method name" }
        return FirFunctionMatcher.NameOnly(methodName)
    }

    val closeParenIndex = findMatchingCloseParen(signature, openParenIndex)
    check(closeParenIndex > openParenIndex) { "Unmatched parenthesis" }

    val methodName = signature.substring(0, openParenIndex).replace("`", "").trim()
    check(methodName.isNotEmpty()) { "Empty method name" }

    val rawParams = signature.substring(openParenIndex + 1, closeParenIndex)
    val params = rawParams.splitParams().map { normalizeTypeSpec(it) }

    val trailing = signature.substring(closeParenIndex + 1).trim()
    val returnType = if (trailing.isEmpty()) {
        null
    } else {
        check(trailing.startsWith(':')) { "Unexpected trailing characters: $trailing" }
        val rawReturn = trailing.substring(1).trim()
        check(rawReturn.isNotEmpty()) { "Empty return type" }
        normalizeTypeSpec(rawReturn)
    }

    return FirFunctionMatcher.WithParameters(methodName, params, returnType)
}

private fun findSignatureOpenParen(signature: String): Int {
    var inBackticks = false
    for (index in signature.indices) {
        when (signature[index]) {
            '`' -> inBackticks = !inBackticks
            '(' -> if (!inBackticks) return index
            ')' -> if (!inBackticks) error("Unexpected ')' before '('")
        }
    }
    check(!inBackticks) { "Unclosed backtick identifier" }
    return -1
}

private fun findMatchingCloseParen(signature: String, openIndex: Int): Int {
    var depth = 0
    for (index in openIndex until signature.length) {
        when (signature[index]) {
            '(' -> depth++
            ')' -> {
                depth--
                if (depth == 0) return index
            }
        }
    }
    return -1
}

private fun matchesCallableName(symbol: FirCallableSymbol<*>, target: String): Boolean {
    if (symbol.fqName() == target) return true
    if (symbol is FirConstructorSymbol) return false
    return symbol.callableId?.callableName?.asString() == target || symbol.name.asString() == target
}

private fun ConeKotlinType.toMatcherTypeString(): String? =
    when (this) {
        is ConeTypeParameterType -> lookupTag.name.asString()
        is ConeFlexibleType -> lowerBound.toMatcherTypeString()
        else -> classId?.asFqNameString()
    }

private fun normalizeTypeSpec(spec: String): String =
    changeIfLambda(spec) ?: spec

private fun String.splitParams(): List<String> {
    val split = mutableListOf<String>()
    var nestingLevel = 0
    val current = StringBuilder()
    for (ch in this) {
        if (ch == ',' && nestingLevel == 0) {
            split.add(current.toString().trim())
            current.setLength(0)
        } else {
            if (ch == '(') nestingLevel++
            if (ch == ')') nestingLevel--
            check(nestingLevel >= 0) { "Unbalanced parentheses in parameter list" }
            current.append(ch)
        }
    }
    check(nestingLevel == 0) { "Unclosed parentheses in parameter list" }
    val last = current.toString().trim()
    if (last.isNotEmpty()) {
        split.add(last)
    }
    return split
}

private fun changeIfLambda(param: String): String? {
    val isSuspend = param.startsWith("suspend ")
    val body = if (isSuspend) param.removePrefix("suspend ").trim() else param
    val (paramsRaw, _) = splitLambda(body) ?: return null
    val paramCount = paramsRaw.splitParams().count()
    return if (isSuspend) {
        "kotlin.coroutines.SuspendFunction$paramCount"
    } else {
        "kotlin.Function$paramCount"
    }
}

private fun splitLambda(param: String): Pair<String, String>? {
    val lambdaParam = if (param.startsWith('(')) {
        param
    } else {
        // receiver function types pass the receiver as parameter 0 (e.g. Foo.() -> Unit == Function1)
        val receiverEnd = param.indexOf(".(")
        if (receiverEnd <= 0) return null
        val receiver = param.take(receiverEnd)
        "($receiver, ${param.substring(receiverEnd + 2)}"
    }

    var nestingLevel = 0
    val paramsRaw = StringBuilder()
    val returnValue = StringBuilder()

    for (index in 1 until lambdaParam.length) {
        val ch = lambdaParam[index]
        if (nestingLevel >= 0) {
            if (ch == '(') nestingLevel++
            if (ch == ')') nestingLevel--
            if (nestingLevel >= 0) {
                paramsRaw.append(ch)
            }
        } else {
            returnValue.append(ch)
        }
    }

    val returnText = returnValue.toString().trim()
    check(returnText.startsWith("->")) { "Expected '->' in lambda type: $param" }

    return paramsRaw.toString().trim() to returnText.substringAfter("->").trim()
}
