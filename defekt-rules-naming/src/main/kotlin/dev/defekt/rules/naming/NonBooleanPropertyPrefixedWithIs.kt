package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.typeArgumentList
import dev.defekt.fir.utils.unwrappedType
import dev.defekt.rules.naming.util.isPropertyOrPrimaryConstructorProperty
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.functionTypeKind
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.FqName

/**
 * Reports when property with 'is' prefix doesn't have a boolean type.
 * Please check [chapter 8.3.2 on the Java Beans Specification](https://www.oracle.com/java/technologies/javase/javabeans-spec.html).
 *
 * When `allowSingleTypedGenerics` is enabled, single-argument generic wrappers over a boolean (e.g.
 * `StateFlow<Boolean>`, `StateFlow<Boolean?>`, `StateFlow<Boolean>?`) are also accepted, as well as lambda return
 * types of such wrappers (e.g. `() -> StateFlow<Boolean>`).
 *
 * <noncompliant>
 * // allowSingleTypedGenerics = false
 * val isEnabled: Int = 500
 *
 * val isLoading: SomeGenericType<Boolean, Int>
 * </noncompliant>
 *
 * <compliant>
 * val isEnabled: Boolean = false
 *
 * // allowSingleTypedGenerics = true
 * val isLoading: StateFlow<Boolean> = MutableStateFlow(false)
 * </compliant>
 */
class NonBooleanPropertyPrefixedWithIs(config: Config) :
    Rule(
        config,
        "Only boolean property names can start with `is` prefix.",
    ) {

    @Configuration("Treat generic types using Boolean as their single argument as boolean-like")
    private val allowSingleTypedGenerics: Boolean by config(false)

    private val booleanTypes = setOf(
        FqName("kotlin.Boolean"),
        FqName("java.lang.Boolean"),
        FqName("java.util.concurrent.atomic.AtomicBoolean"),
    )

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)

        if (!property.isPropertyOrPrimaryConstructorProperty) {
            return
        }

        val name = property.name.asString()
        if (name.startsWith("is") && name.getOrNull(2)?.isUpperCase() == true) {
            val rawType = property.returnTypeRef.coneTypeOrNull?.fullyExpandedType(session) ?: return
            if (rawType.hasError()) {
                return
            }
            val type = rawType.unwrapFunctionReturnType().fullyExpandedType(session)
            if (type.hasError()) {
                return
            }
            val typeFqName = type.classId?.asSingleFqName() ?: return
            if (typeFqName !in booleanTypes) {
                if (allowSingleTypedGenerics) {
                    val argType = type.typeArgumentList().singleOrNull()?.type?.fullyExpandedType(session)
                    val argFqName = argType?.classId?.asSingleFqName()
                    if (argFqName in booleanTypes) {
                        return
                    }
                }
                reportFinding(property, name, typeFqName)
            }
        }
    }

    private fun ConeKotlinType.unwrapFunctionReturnType(): ConeKotlinType {
        val unwrapped = unwrappedType
        return if (unwrapped.functionTypeKind(session) != null) {
            unwrapped.typeArguments.lastOrNull()?.type ?: unwrapped
        } else {
            unwrapped
        }
    }

    private fun reportFinding(property: FirProperty, name: String, typeFqName: FqName) {
        val typeName = typeFqName.shortName().asString()
        val finding = Finding(
            Entity.from(property, fileContext),
            message = "Non-boolean properties shouldn't start with 'is' prefix. Actual type of $name: $typeName",
        )
        report(finding)
    }
}
