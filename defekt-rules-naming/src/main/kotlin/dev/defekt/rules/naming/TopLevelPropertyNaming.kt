package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isConst
import dev.defekt.fir.utils.isExtension
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isTopLevel
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import org.jetbrains.kotlin.fir.declarations.FirProperty

/**
 * Reports top level property names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
class TopLevelPropertyNaming(config: Config) :
    Rule(config, "Top level property names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val constantPattern: Regex by config("[A-Z][_A-Z0-9]*") { it.toRegex() }

    @Configuration("naming pattern")
    private val propertyPattern: Regex by config("[A-Za-z][_A-Za-z0-9]*") { it.toRegex() }

    @Configuration("naming pattern")
    private val privatePropertyPattern: Regex by config("_?[A-Za-z][_A-Za-z0-9]*") { it.toRegex() }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)
        if (!property.isRealPropertyDeclaration || !property.isTopLevel || property.isExtension) {
            return
        }

        if (property.isConst) {
            handleConstant(property)
        } else {
            handleProperty(property)
        }
    }

    private fun handleConstant(property: FirProperty) {
        if (!property.name.asString().matches(constantPattern)) {
            report(property, "Top level constant names should match the pattern: $constantPattern")
        }
    }

    private fun handleProperty(property: FirProperty) {
        val name = property.name.asString()
        if (property.isPrivate) {
            if (!name.matches(privatePropertyPattern)) {
                report(property, "Private top level property names should match the pattern: $privatePropertyPattern")
            }
        } else if (!name.matches(propertyPattern)) {
            report(property, "Top level property names should match the pattern: $propertyPattern")
        }
    }

    private fun report(property: FirProperty, message: String) {
        report(
            Finding(
                Entity.atName(property, fileContext),
                message = message,
            ),
        )
    }

    companion object {
        const val CONSTANT_PATTERN = "constantPattern"
    }
}
