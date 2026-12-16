package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isConst
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isPropertyOrPrimaryConstructorProperty
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Reports boolean property names that do not follow the specified naming convention.
 *
 * <noncompliant>
 * val progressBar: Boolean = true
 * </noncompliant>
 *
 * <compliant>
 * val hasProgressBar: Boolean = true
 * </compliant>
 */
class BooleanPropertyNaming(config: Config) :
    Rule(
        config,
        "Boolean property name should follow the naming convention set in detekt's configuration.",
    ) {

    @Configuration("naming pattern")
    private val allowedPattern: Regex by config("^(is|has|are)", String::toRegex)

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isPropertyOrPrimaryConstructorProperty) {
            return
        }

        val name = property.name.asString()
        val returnClassId = property.returnTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId
        val isBooleanType = returnClassId == StandardClassIds.Boolean || returnClassId == JAVA_BOOLEAN_CLASS_ID
        val isNonConstantBooleanType = isBooleanType && !property.isConst

        if (isNonConstantBooleanType && !name.contains(allowedPattern) && !property.isOverride) {
            report(
                Finding(
                    Entity.atName(property, fileContext),
                    message = "Boolean property name should match a $allowedPattern pattern. Actual name is $name",
                ),
            )
        }
    }

    companion object {
        private val JAVA_BOOLEAN_CLASS_ID = ClassId(FqName("java.lang"), Name.identifier("Boolean"))
    }
}
