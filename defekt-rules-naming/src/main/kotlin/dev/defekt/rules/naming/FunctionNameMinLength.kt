package dev.defekt.rules.naming

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isOperator
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

/**
 * Reports when very short function names are used.
 */
@Alias("FunctionMinNameLength")
class FunctionNameMinLength(config: Config) :
    Rule(config, "Function names should not be shorter than the minimum set in detekt's configuration.") {

    @Configuration("minimum name length")
    private val minimumFunctionNameLength: Int by config(3)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (namedFunction.source?.kind !is KtRealSourceElementKind ||
            namedFunction.isOverride ||
            namedFunction.isOperator
        ) {
            return
        }
        val functionName = namedFunction.name.asString()
        if (functionName.length < minimumFunctionNameLength) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    message = "Function names should be at least $minimumFunctionNameLength characters long.",
                ),
            )
        }
    }
}
