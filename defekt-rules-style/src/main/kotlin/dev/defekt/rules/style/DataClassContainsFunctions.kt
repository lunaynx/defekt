package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isOperator
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule reports functions inside data classes which have not been marked as a conversion function.
 *
 * Data classes should mainly be used to store data. This rule assumes that they should not contain any extra functions
 * aside functions that help with converting objects from/to one another.
 * Data classes will automatically have a generated `equals`, `toString` and `hashCode` function by the compiler.
 *
 * <noncompliant>
 * data class DataClassWithFunctions(val i: Int) {
 *     fun foo() { }
 * }
 * </noncompliant>
 */
class DataClassContainsFunctions(config: Config) :
    Rule(
        config,
        "Data classes should mainly be used to store data and should not have any extra functions " +
            "(Compiler will automatically generate equals, toString and hashCode functions).",
    ) {

    @Configuration("allowed conversion function names")
    private val conversionFunctionPrefix: List<String> by config(listOf("to"))

    @Configuration("allows overloading an operator")
    private val allowOperators by config(false)

    // direct declarations are read to inspect functions declared directly in this data class
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isData) {
            regularClass.declarations
                .filterIsInstance<FirNamedFunction>()
                .filter { it.origin == FirDeclarationOrigin.Source && it.source?.kind is KtRealSourceElementKind }
                .forEach { checkFunction(regularClass, it) }
        }
        super.visitRegularClass(regularClass)
    }

    private fun checkFunction(klass: FirRegularClass, function: FirNamedFunction) {
        if (function.isOverride) return

        val functionName = function.name.asString()
        if (conversionFunctionPrefix.any { functionName.startsWith(it) }) return
        if (allowOperators && function.isOperator) return

        report(
            Finding(
                Entity.atName(function, fileContext),
                "The data class ${klass.name.asString()} contains functions which are not registered " +
                    "conversion functions. The offending method is called $functionName",
            ),
        )
    }
}
