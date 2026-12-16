package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isAnnotationClass
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.isSealed
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * A class which only contains utility variables and functions with no concrete implementation can be refactored
 * into an `object` or a class with a non-public constructor.
 * Furthermore, this rule reports utility classes which are not final.
 *
 * <noncompliant>
 * class UtilityClassViolation {
 *
 *     // public constructor here
 *     constructor() {
 *         // ...
 *     }
 *
 *     companion object {
 *         val i = 0
 *     }
 * }
 *
 * open class UtilityClassViolation private constructor() {
 *
 *     // ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * class UtilityClass {
 *
 *     private constructor() {
 *         // ...
 *     }
 *
 *     companion object {
 *         val i = 0
 *     }
 * }
 * object UtilityClass {
 *
 *     val i = 0
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class UtilityClassWithPublicConstructor(config: Config) :
    Rule(
        config,
        "The class declaration is unnecessary because it only contains utility functions. " +
            "An object declaration should be used instead.",
    ) {

    // inspects declared members directly on the source class AST
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (canBeCheckedForUtilityClass(regularClass)) {
            val utilityClassConstructor = UtilityClassConstructor(regularClass)
            if (hasOnlyUtilityClassMembers(regularClass.declarations)) {
                if (utilityClassConstructor.hasPublicConstructorWithoutParameters()) {
                    report(
                        Finding(
                            Entity.from(regularClass, fileContext),
                            "The class ${regularClass.name} only contains" +
                                " utility functions. Consider defining it as an object.",
                        ),
                    )
                } else if (
                    regularClass.isOpen &&
                    utilityClassConstructor.hasNonPublicConstructorWithoutParameters()
                ) {
                    report(
                        Finding(
                            Entity.from(regularClass, fileContext),
                            "The utility class ${regularClass.name} should be final.",
                        ),
                    )
                }
            }
        }
        super.visitRegularClass(regularClass)
    }

    private fun canBeCheckedForUtilityClass(klass: FirRegularClass): Boolean =
        !klass.isInterface &&
            !klass.isObject &&
            !klass.isAnnotationClass &&
            !klass.isSealed &&
            klass.superTypeRefs.none { it.source?.kind == KtRealSourceElementKind }

    private fun hasOnlyUtilityClassMembers(declarations: List<FirDeclaration>): Boolean {
        val bodyDeclarations = declarations.filter { declaration ->
            val source = declaration.source ?: return@filter false
            if (source.kind != KtRealSourceElementKind) return@filter false
            if (declaration is FirConstructor && declaration.isPrimary) return@filter false
            if (declaration is FirProperty && source.elementType == KtNodeTypes.VALUE_PARAMETER) return@filter false
            true
        }
        if (bodyDeclarations.isEmpty()) {
            return false
        }
        var containsCompanionObject = false
        var isUtilityClassCandidate = true
        for (declaration in bodyDeclarations) {
            if (declaration is FirRegularClass && declaration.isCompanion) {
                containsCompanionObject = true
            } else if (declaration !is FirConstructor && declaration !is FirAnonymousInitializer) {
                isUtilityClassCandidate = false
            }
        }
        return containsCompanionObject && isUtilityClassCandidate
    }

    private class UtilityClassConstructor(private val klass: FirRegularClass) {

        fun hasPublicConstructorWithoutParameters(): Boolean = hasConstructorWithoutParameters(true)

        fun hasNonPublicConstructorWithoutParameters(): Boolean = hasConstructorWithoutParameters(false)

        // inspects declared constructors directly on the source class AST
        @OptIn(DirectDeclarationsAccess::class)
        private fun hasConstructorWithoutParameters(publicModifier: Boolean): Boolean {
            val constructors = klass.declarations.filterIsInstance<FirConstructor>()
            val primaryConstructor = constructors.firstOrNull { it.isPrimary }
            if (primaryConstructor != null) {
                return primaryConstructor.isPublic == publicModifier && primaryConstructor.valueParameters.isEmpty()
            }
            val secondaryConstructors = constructors.filter { !it.isPrimary }
            return secondaryConstructors.isEmpty() ||
                secondaryConstructors.any { it.isPublic == publicModifier && it.valueParameters.isEmpty() }
        }
    }
}
