package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isEqualsFunction
import dev.defekt.fir.utils.isHashCodeFunction
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.utils.fromPrimaryConstructor
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.references.FirNamedReference
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * When a class overrides both equals() and hashCode(), both methods should typically use the
 * same set of properties. Using fields in hashCode() that are not compared in equals() or vice versa
 * can lead to bugs where equal objects have different hash codes, or unequal objects have identical hash codes.
 *
 * The rule is not applied when equals() or hashCode() passes `this` to another function, because
 * the properties compared by that function are not visible.
 *
 * <noncompliant>
 * class Person(val name: String, val age: Int) {
 *     override fun equals(other: Any?): Boolean {
 *         if (this === other) return true
 *         if (other !is Person) return false
 *         return name == other.name && age == other.age
 *     }
 *
 *     override fun hashCode(): Int {
 *         return name.hashCode()
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Person(val name: String, val age: Int) {
 *     override fun equals(other: Any?): Boolean {
 *         if (this === other) return true
 *         if (other !is Person) return false
 *         return name == other.name && age == other.age
 *     }
 *
 *     override fun hashCode(): Int {
 *         return name.hashCode() * 31 + age.hashCode()
 *     }
 * }
 * </compliant>
 */
class EqualsWithHashCodeUseSameFields(config: Config) :
    Rule(
        config,
        "Classes overriding equals() and hashCode() should use consistent properties across both methods."
    ) {

    @Configuration("Whether hashCode() is allowed to use a subset of properties used in equals().")
    private val allowHashCodeSubset: Boolean by config(false)

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isData) return

        val declarations = directDeclarations(regularClass)
        val functions = declarations
            .filterIsInstance<FirNamedFunction>()
            .filter { it.source?.kind == KtRealSourceElementKind }
        val equalsFunction = functions.firstOrNull { it.isOverride && it.isEqualsFunction }
        val hashCodeFunction = functions.firstOrNull { it.isOverride && it.isHashCodeFunction }

        if (equalsFunction != null && hashCodeFunction != null) {
            val classPropertyNames = declarations
                .filterIsInstance<FirProperty>()
                .filter { it.source?.kind == KtRealSourceElementKind || it.fromPrimaryConstructor == true }
                .map { it.name.asString() }
                .toSet()

            if (classPropertyNames.isNotEmpty() &&
                !equalsFunction.isDelegating() &&
                !hashCodeFunction.isDelegating()
            ) {
                val equalsFields = extractReferencedFields(equalsFunction, classPropertyNames)
                val hashCodeFields = extractReferencedFields(hashCodeFunction, classPropertyNames)

                val missingInHashCode = equalsFields - hashCodeFields
                val missingInEquals = hashCodeFields - equalsFields

                val message = mismatchMessage(missingInHashCode, missingInEquals)
                if (message != null) {
                    report(Finding(Entity.atName(regularClass, fileContext), message))
                }
            }
        }

        super.visitRegularClass(regularClass)
    }

    // inspects only direct source members of the current class without resolving supertypes
    @OptIn(DirectDeclarationsAccess::class)
    private fun directDeclarations(regularClass: FirRegularClass): List<FirDeclaration> =
        regularClass.declarations

    private fun extractReferencedFields(
        function: FirNamedFunction,
        classProperties: Set<String>,
    ): Set<String> {
        val body = function.body ?: return emptySet()
        val referenced = mutableSetOf<String>()
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (element is FirQualifiedAccessExpression) {
                        val name = (element.calleeReference as? FirNamedReference)?.name?.asString()
                        if (name != null && name in classProperties) {
                            val _ = referenced.add(name)
                        }
                    }
                    element.acceptChildren(this)
                }
            }
        )
        return referenced
    }

    private fun mismatchMessage(missingInHashCode: Set<String>, missingInEquals: Set<String>): String? =
        when {
            missingInEquals.isNotEmpty() && (!allowHashCodeSubset && missingInHashCode.isNotEmpty()) -> {
                "Properties used in equals() and hashCode() do not match. " +
                    "Missing in hashCode(): ${missingInHashCode.sorted().joinToString(", ")}; " +
                    "missing in equals(): ${missingInEquals.sorted().joinToString(", ")}."
            }

            missingInEquals.isNotEmpty() -> {
                "Properties used in hashCode() are missing in equals(): " +
                    "${missingInEquals.sorted().joinToString(", ")}."
            }

            !allowHashCodeSubset && missingInHashCode.isNotEmpty() -> {
                "Properties used in equals() are missing in hashCode(): " +
                    "${missingInHashCode.sorted().joinToString(", ")}."
            }

            else -> null
        }

    private fun FirNamedFunction.isDelegating(): Boolean {
        val body = body ?: return false
        var delegates = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (delegates) return
                    element.acceptChildren(this)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    if (delegates) return
                    if (functionCall.arguments.any(::containsExplicitThisArgument)) {
                        delegates = true
                        return
                    }
                    super.visitFunctionCall(functionCall)
                }
            }
        )
        return delegates
    }

    private fun containsExplicitThisArgument(expression: FirExpression): Boolean =
        when (expression) {
            is FirThisReceiverExpression -> expression.source?.kind == KtRealSourceElementKind
            is FirWrappedArgumentExpression -> containsExplicitThisArgument(expression.expression)
            is FirVarargArgumentsExpression -> expression.arguments.any(::containsExplicitThisArgument)
            else -> false
        }
}
