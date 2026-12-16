package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.effectiveVisibility
import dev.defekt.fir.utils.isFlexible
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isPublic
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.descriptors.EffectiveVisibility
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/*
 * Based on code from Kotlin project:
 * https://github.com/JetBrains/kotlin/blob/1.3.50/idea/src/org/jetbrains/kotlin/idea/intentions/SpecifyTypeExplicitlyIntention.kt#L86-L107
 */

/**
 * Platform types must be declared explicitly in public APIs to prevent unexpected errors.
 *
 * <noncompliant>
 * class Person {
 *     fun apiCall() = System.getProperty("propertyName")
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Person {
 *     fun apiCall(): String = System.getProperty("propertyName")
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class HasPlatformType(config: Config) :
    Rule(
        config,
        "Platform types must be declared explicitly in public APIs."
    ) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        checkDeclaration(namedFunction, namedFunction.name.asString())
    }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)
        checkDeclaration(property, property.name.asString())
    }

    private fun checkDeclaration(declaration: FirCallableDeclaration, name: String) {
        if (declaration.source?.kind != KtRealSourceElementKind) return
        if (declaration.isLocal) return
        if (declaration.effectiveVisibility == EffectiveVisibility.Local) return
        if (!declaration.isPublic) return
        if (declaration.returnTypeRef.source?.kind == KtRealSourceElementKind) return

        val returnType = declaration.returnTypeRef.coneTypeOrNull ?: return
        if (returnType.isFlexible) {
            report(
                declaration,
                "$name has implicit platform type. Type must be declared explicitly."
            )
        }
    }
}
