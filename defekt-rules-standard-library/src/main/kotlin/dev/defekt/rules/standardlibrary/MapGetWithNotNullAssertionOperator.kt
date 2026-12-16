package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isMap
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.lowerBoundIfFlexible
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.unwrapSubstitutionOverrides
import org.jetbrains.kotlin.name.Name

private val GET_FUNCTION_NAME = Name.identifier("get")
private val KEY_PARAMETER_NAME = Name.identifier("K")
private val VALUE_PARAMETER_NAME = Name.identifier("V")

/**
 * Reports calls of the map access methods `map[]` or `map.get()` with a not-null assertion operator `!!`.
 * This may result in a NullPointerException.
 * Preferred access methods are `map[]` without `!!`, `map.getValue()`, `map.getOrDefault()` or `map.getOrElse()`.
 *
 * Based on an IntelliJ IDEA inspection MapGetWithNotNullAssertionOperatorInspection.
 *
 * <noncompliant>
 * val map = emptyMap<String, String>()
 * map["key"]!!
 *
 * val map = emptyMap<String, String>()
 * map.get("key")!!
 * </noncompliant>
 *
 * <compliant>
 * val map = emptyMap<String, String>()
 * map["key"]
 *
 * val map = emptyMap<String, String>()
 * map.getValue("key")
 *
 * val map = emptyMap<String, String>()
 * map.getOrDefault("key", "")
 *
 * val map = emptyMap<String, String>()
 * map.getOrElse("key", { "" })
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class MapGetWithNotNullAssertionOperator(config: Config) :
    Rule(
        config,
        "map.get() with not-null assertion operator (!!) can result in a NullPointerException. " +
            "Consider usage of map.getValue(), map.getOrDefault() or map.getOrElse() instead.",
    ) {

    override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
        if (checkNotNullCall.isMapGet()) {
            report(checkNotNullCall, "map.get() with not-null assertion operator (!!)")
        }
        super.visitCheckNotNullCall(checkNotNullCall)
    }

    private fun FirCheckNotNullCall.isMapGet(): Boolean {
        val call = argument as? FirFunctionCall ?: return false
        val receiver = call.explicitReceiver ?: call.dispatchReceiver ?: return false
        if (!receiver.resolvedType.isMap(session)) return false

        val functionSymbol = call.calleeSymbol() as? FirFunctionSymbol<*> ?: return false
        if (functionSymbol.name != GET_FUNCTION_NAME) return false

        val original = functionSymbol.unwrapSubstitutionOverrides()
        val singleParam = original.valueParameterSymbols.singleOrNull() ?: return false
        return singleParam.resolvedReturnType.typeParameterName() == KEY_PARAMETER_NAME &&
            original.resolvedReturnType.typeParameterName() == VALUE_PARAMETER_NAME
    }

    private fun ConeKotlinType.typeParameterName(): Name? =
        (lowerBoundIfFlexible() as? ConeTypeParameterType)?.lookupTag?.name
}
