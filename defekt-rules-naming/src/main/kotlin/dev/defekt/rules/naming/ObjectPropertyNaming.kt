package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isAnonymousObject
import dev.defekt.fir.utils.isConst
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isTopLevel
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports property names inside objects that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("ObjectPropertyName")
class ObjectPropertyNaming(config: Config) :
    Rule(config, "Property names inside objects should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val constantPattern: Regex by config("[A-Za-z][_A-Za-z0-9]*") { it.toRegex() }

    @Configuration("naming pattern")
    private val propertyPattern: Regex by config("[A-Za-z][_A-Za-z0-9]*") { it.toRegex() }

    @Configuration("naming pattern")
    private val privatePropertyPattern: Regex by config("(_)?[A-Za-z][_A-Za-z0-9]*") { it.toRegex() }

    private val classStack = ArrayDeque<FirClass>()

    override fun preVisit(root: FirFile) {
        classStack.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        classStack.addLast(regularClass)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = classStack.removeLast()
        }
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        classStack.addLast(anonymousObject)
        try {
            super.visitAnonymousObject(anonymousObject)
        } finally {
            val _ = classStack.removeLast()
        }
    }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isPropertyOfObjectDeclaration()) {
            return
        }

        if (property.isConst) {
            handleConstant(property)
        } else {
            handleProperty(property)
        }
    }

    private fun FirProperty.isPropertyOfObjectDeclaration(): Boolean {
        if (!isRealPropertyDeclaration || isLocal || isTopLevel) {
            return false
        }
        val enclosing = classStack.lastOrNull() ?: return false
        return enclosing.isObject || enclosing.isAnonymousObject
    }

    private fun handleConstant(property: FirProperty) {
        if (!property.name.asString().matches(constantPattern)) {
            report(property, "Object constant names should match the pattern: $constantPattern")
        }
    }

    private fun handleProperty(property: FirProperty) {
        val name = property.name.asString()
        if (property.isPrivate) {
            if (!name.matches(privatePropertyPattern)) {
                report(property, "Private object property names should match the pattern: $privatePropertyPattern")
            }
        } else if (!name.matches(propertyPattern)) {
            report(property, "Object property names should match the pattern: $propertyPattern")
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
}
