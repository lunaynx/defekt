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
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isTopLevel
import dev.defekt.rules.naming.util.isExcludedClassOrObject
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import dev.defekt.rules.naming.util.isSingleUnderscore
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports variable names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("PropertyName")
class VariableNaming(config: Config) :
    Rule(config, "Variable names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val variablePattern: Regex by config("[a-z][A-Za-z0-9]*", String::toRegex)

    @Configuration("naming pattern")
    private val privateVariablePattern: Regex by config("(_)?[a-z][A-Za-z0-9]*", String::toRegex)

    @Configuration("ignores variables in classes which match this regex")
    private val excludeClassPattern: Regex by config("$^", String::toRegex)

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

        if (!property.isRealPropertyDeclaration || property.isPropertyTopLevelOrInObject()) {
            return
        }
        if (property.isSingleUnderscore(lightTree) ||
            classStack.lastOrNull().isExcludedClassOrObject(excludeClassPattern)
        ) {
            return
        }
        if (property.isOverride) {
            return
        }

        val identifier = property.name.asString()
        if (property.isPrivate) {
            if (!identifier.matches(privateVariablePattern)) {
                report(property, "Private variable names should match the pattern: $privateVariablePattern")
            }
        } else if (!identifier.matches(variablePattern)) {
            report(property, "Variable names should match the pattern: $variablePattern")
        }
    }

    private fun FirProperty.isPropertyTopLevelOrInObject(): Boolean =
        name.isSpecial ||
            classStack.any { it.isObject || it.isAnonymousObject } ||
            isTopLevel

    private fun report(property: FirProperty, message: String) {
        report(
            Finding(
                Entity.atName(property, fileContext),
                message = message,
            ),
        )
    }

    companion object {
        const val EXCLUDE_CLASS_PATTERN = "excludeClassPattern"
    }
}
