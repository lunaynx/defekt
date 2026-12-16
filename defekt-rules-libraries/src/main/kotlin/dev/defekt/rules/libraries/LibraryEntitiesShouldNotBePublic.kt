package dev.defekt.rules.libraries

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isInner
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.isTopLevel
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirTypeAlias

/**
 * Library typealias and classes should be internal or private.
 *
 * <noncompliant>
 * // code from a library
 * class A
 * </noncompliant>
 *
 * <compliant>
 * // code from a library
 * internal class A
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class LibraryEntitiesShouldNotBePublic(config: Config) : Rule(config, "Library classes should not be public.") {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isObject || regularClass.isInner) {
            return
        }

        if (regularClass.isPublic) {
            report(Finding(Entity.from(regularClass, fileContext), "Class ${regularClass.name} should not be public"))
        }
    }

    override fun visitTypeAlias(typeAlias: FirTypeAlias) {
        if (typeAlias.isPublic) {
            report(
                Finding(
                    Entity.from(typeAlias, fileContext),
                    "TypeAlias ${typeAlias.name} should not be public",
                ),
            )
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.isTopLevel && namedFunction.isPublic) {
            report(
                Finding(
                    Entity.from(namedFunction, fileContext),
                    "Top level function ${namedFunction.name} should not be public",
                ),
            )
        }
    }
}
