package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isTopLevel
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isNullableAny

/**
 * Reports equals() methods which take in a wrongly typed parameter.
 * Correct implementations of the equals() method should only take in a parameter of type Any?
 * See: https://kotlinlang.org/api/latest/jvm/stdlib/kotlin/-any/equals.html.
 *
 * <noncompliant>
 * class Foo {
 *
 *     fun equals(other: String): Boolean {
 *         return super.equals(other)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Foo {
 *
 *     fun equals(other: Any?): Boolean {
 *         return super.equals(other)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class WrongEqualsTypeParameter(config: Config) :
    Rule(
        config,
        "Wrong parameter type for `equals()` method found. To correctly override the `equals()` method use `Any?`.",
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isInterface) {
            return
        }
        super.visitRegularClass(regularClass)
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.name.asString() == "equals" &&
            !namedFunction.isTopLevel &&
            !namedFunction.isLocal &&
            namedFunction.hasWrongEqualsSignature()
        ) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "equals() methods should only take one parameter " +
                        "of type Any?.",
                ),
            )
        }
        super.visitNamedFunction(namedFunction)
    }

    private fun FirNamedFunction.hasWrongEqualsSignature(): Boolean {
        if (valueParameters.size != 1) return false
        val paramType = valueParameters.single().returnTypeRef.coneTypeOrNull ?: return false
        return !paramType.isNullableAny
    }
}
