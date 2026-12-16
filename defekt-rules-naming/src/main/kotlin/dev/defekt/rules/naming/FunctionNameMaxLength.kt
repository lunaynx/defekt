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
 * Reports when very long function names are used.
 */
@Alias("FunctionMaxNameLength")
class FunctionNameMaxLength(config: Config) :
    Rule(config, "Function names should not be longer than the maximum set in detekt's configuration.") {

    @Configuration("maximum name length")
    private val maximumFunctionNameLength: Int by config(DEFAULT_MAXIMUM_FUNCTION_NAME_LENGTH)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (namedFunction.source?.kind !is KtRealSourceElementKind ||
            namedFunction.isOverride ||
            namedFunction.isOperator
        ) {
            return
        }
        val functionName = namedFunction.name.asString()
        if (functionName.length > maximumFunctionNameLength) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    message = "Function names should be at most $maximumFunctionNameLength characters long.",
                ),
            )
        }
    }

    companion object {
        const val DEFAULT_MAXIMUM_FUNCTION_NAME_LENGTH = 30
    }
}
