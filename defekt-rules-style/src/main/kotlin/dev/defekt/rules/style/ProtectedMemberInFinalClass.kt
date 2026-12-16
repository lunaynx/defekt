package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isEnumClass
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isProtected
import dev.defekt.fir.utils.isSealed
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isUnit

/**
 * Kotlin classes are `final` by default. Thus classes which are not marked as `open` should not contain any `protected`
 * members. Consider using `private` or `internal` modifiers instead.
 *
 * <noncompliant>
 * class ProtectedMemberInFinalClass {
 *     protected var i = 0
 * }
 * </noncompliant>
 *
 * <compliant>
 * class ProtectedMemberInFinalClass {
 *     private var i = 0
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class ProtectedMemberInFinalClass(config: Config) :
    Rule(
        config,
        "Member with protected visibility in final class is private. Consider using private or internal as modifier.",
    ) {

    // direct class declarations are inspected read-only to check protected member modifiers
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (isFinalClass(regularClass)) {
            regularClass.declarations
                .filterIsInstance<FirMemberDeclaration>()
                .forEach(::checkMember)
        }
        visitElement(regularClass)
    }

    private fun isFinalClass(klass: FirRegularClass): Boolean =
        !klass.isInterface &&
            !klass.isObject &&
            !klass.isAbstract &&
            !klass.isOpen &&
            !klass.isSealed &&
            !klass.isEnumClass

    private fun checkMember(declaration: FirMemberDeclaration) {
        val source = declaration.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val isJvmFinalizeFunction = declaration is FirNamedFunction && declaration.isJvmFinalizeFunction()
        if (declaration.isProtected && !declaration.isOverride && !isJvmFinalizeFunction) {
            report(declaration, description)
        }
    }

    private fun FirNamedFunction.isJvmFinalizeFunction(): Boolean =
        name.asString() == "finalize" &&
            valueParameters.isEmpty() &&
            typeParameters.isEmpty() &&
            receiverParameter == null &&
            (returnTypeRef.coneTypeOrNull?.isUnit != false)
}
