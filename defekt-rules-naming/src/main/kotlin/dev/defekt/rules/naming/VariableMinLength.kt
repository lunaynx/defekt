package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import dev.defekt.rules.naming.util.isSingleUnderscore
import org.jetbrains.kotlin.fir.declarations.FirProperty

/**
 * Reports when very short variable names are used.
 */
class VariableMinLength(config: Config) :
    Rule(config, "Variable names should not be shorter than the minimum set in detekt's configuration.") {

    @Configuration("minimum name length")
    private val minimumVariableNameLength: Int by config(DEFAULT_MINIMUM_VARIABLE_NAME_LENGTH)

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isRealPropertyDeclaration || property.isOverride) {
            return
        }
        if (property.isSingleUnderscore(lightTree) || property.name.isSpecial) {
            return
        }

        val propertyName = property.name.asString()
        if (propertyName.length < minimumVariableNameLength) {
            report(
                Finding(
                    Entity.atName(property, fileContext),
                    message = "Variable names should be at least $minimumVariableNameLength characters long.",
                ),
            )
        }
    }

    companion object {
        const val MINIMUM_VARIABLE_NAME_LENGTH = "minimumVariableNameLength"
        private const val DEFAULT_MINIMUM_VARIABLE_NAME_LENGTH = 1
    }
}
