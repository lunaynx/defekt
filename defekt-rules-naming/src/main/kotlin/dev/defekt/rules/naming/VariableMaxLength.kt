package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import org.jetbrains.kotlin.fir.declarations.FirProperty

/**
 * Reports when very long variable names are used.
 */
class VariableMaxLength(config: Config) :
    Rule(config, "Variable names should not be longer than the maximum set in detekt's configuration.") {

    @Configuration("maximum name length")
    private val maximumVariableNameLength: Int by config(DEFAULT_MAXIMUM_VARIABLE_NAME_LENGTH)

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isRealPropertyDeclaration || property.isOverride || property.name.isSpecial) {
            return
        }

        val propertyName = property.name.asString()
        if (propertyName.length > maximumVariableNameLength) {
            report(
                Finding(
                    Entity.atName(property, fileContext),
                    message = "Variable names should be at most $maximumVariableNameLength characters long.",
                ),
            )
        }
    }

    companion object {
        private const val DEFAULT_MAXIMUM_VARIABLE_NAME_LENGTH = 64
    }
}
