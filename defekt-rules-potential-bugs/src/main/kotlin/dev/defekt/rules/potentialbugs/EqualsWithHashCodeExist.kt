package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isEqualsFunction
import dev.defekt.fir.utils.isHashCodeFunction
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * When a class overrides the equals() method it should also override the hashCode() method.
 *
 * All hash-based collections depend on objects meeting the equals-contract. Two equal objects must produce the
 * same hashcode. When inheriting equals or hashcode, override the inherited and call the super method for
 * clarification.
 *
 * <noncompliant>
 * class Foo {
 *
 *     override fun equals(other: Any?): Boolean {
 *         return super.equals(other)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Foo {
 *
 *     override fun equals(other: Any?): Boolean {
 *         return super.equals(other)
 *     }
 *
 *     override fun hashCode(): Int {
 *         return super.hashCode()
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class EqualsWithHashCodeExist(config: Config) :
    Rule(
        config,
        "Always override hashCode when you override equals. " +
            "All hash-based collections depend on objects meeting the equals-contract. " +
            "Two equal objects must produce the same hashcode. When inheriting equals or hashcode, " +
            "override the inherited and call the super method for clarification."
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isData) return
        checkClass(regularClass)
        super.visitRegularClass(regularClass)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        checkClass(anonymousObject)
        super.visitAnonymousObject(anonymousObject)
    }

    private fun checkClass(klass: FirClass) {
        val memberFunctions = directFunctions(klass)
        val hasEquals = memberFunctions.any { it.isOverride && it.isEqualsFunction }
        val hasHashCode = memberFunctions.any { it.isOverride && it.isHashCodeFunction }

        if (hasEquals xor hasHashCode) {
            report(
                Finding(
                    Entity.atName(klass, fileContext),
                    "A class should always override hashCode " +
                        "when overriding equals and the other way around."
                )
            )
        }
    }

    // inspects only direct source members of the current class without resolving supertypes
    @OptIn(DirectDeclarationsAccess::class)
    private fun directFunctions(klass: FirClass): List<FirNamedFunction> =
        klass.declarations
            .filterIsInstance<FirNamedFunction>()
            .filter { it.source?.kind == KtRealSourceElementKind }
}
