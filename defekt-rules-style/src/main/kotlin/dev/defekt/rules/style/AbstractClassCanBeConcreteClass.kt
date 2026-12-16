package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isInterface
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.scopes.processAllCallables
import org.jetbrains.kotlin.fir.scopes.unsubstitutedScope

/**
 * This rule inspects `abstract` classes. Abstract classes which do not define any `abstract` members should instead be
 * refactored into concrete classes.
 *
 * <noncompliant>
 * abstract class OnlyConcreteMembersInAbstractClass { // violation: no abstract members
 *
 *     val i: Int = 0
 *     fun f() { }
 * }
 * </noncompliant>
 *
 * <compliant>
 * interface OnlyAbstractMembersInInterface {
 *     val i: Int
 *     fun f()
 * }
 *
 * class OnlyConcreteMembersInClass {
 *     val i: Int = 0
 *     fun f() { }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class AbstractClassCanBeConcreteClass(config: Config) :
    Rule(
        config,
        "An abstract class is unnecessary. May be refactored to a concrete class.",
    ) {

    private val noAbstractMember =
        "An abstract class without an abstract member can be refactored to a concrete class."

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        regularClass.check()
    }

    private fun FirRegularClass.check() {
        if (isInterface || !isAbstract) return
        val members = members()
        when {
            members.isNotEmpty() -> checkMembers(members)

            hasConstructorParameter() ->
                report(Finding(Entity.atName(this, fileContext), noAbstractMember))
        }
    }

    private fun FirRegularClass.checkMembers(members: List<FirCallableDeclaration>) {
        val (abstractMembers, _) = members.partition { it.isAbstract }
        if (abstractMembers.isEmpty() && !hasInheritedAbstractMember()) {
            report(Finding(Entity.atName(this, fileContext), noAbstractMember))
        }
    }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.members(): List<FirCallableDeclaration> =
        declarations.filterIsInstance<FirCallableDeclaration>().filter { declaration ->
            when (declaration) {
                is FirConstructor -> !declaration.isPrimary && declaration.source?.kind is KtRealSourceElementKind

                is FirProperty -> declaration.source?.kind is KtRealSourceElementKind ||
                    declaration.source?.kind == KtFakeSourceElementKind.PropertyFromParameter

                else -> declaration.source?.kind is KtRealSourceElementKind
            }
        }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.hasConstructorParameter(): Boolean =
        declarations.filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary }
            ?.valueParameters
            ?.isNotEmpty() == true

    private fun FirRegularClass.hasInheritedAbstractMember(): Boolean {
        if (superTypeRefs.none { it.source?.kind is KtRealSourceElementKind }) return false
        val scope = unsubstitutedScope(
            useSiteSession = session,
            scopeSession = fileContext.checkerContext.scopeSession,
            withForcedTypeCalculator = false,
            memberRequiredPhase = null,
        )
        var hasAbstract = false
        scope.processAllCallables { callable ->
            if (callable.modality == Modality.ABSTRACT) {
                hasAbstract = true
            }
        }
        return hasAbstract
    }
}
