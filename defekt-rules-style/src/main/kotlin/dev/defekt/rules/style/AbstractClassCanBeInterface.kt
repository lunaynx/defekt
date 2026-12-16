package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isProtected
import dev.defekt.fir.utils.isSealed
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.utils.isConst
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.references.toResolvedPropertySymbol
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.scopes.processAllCallables
import org.jetbrains.kotlin.fir.scopes.unsubstitutedScope
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule inspects `abstract` classes. In case an `abstract class` does not define any
 * `abstract` members, it should instead be refactored into an interface. It will also check for potential migrations
 * from `sealed class` to `sealed interface`, using the same rules.
 *
 * <noncompliant>
 * abstract class OnlyAbstractMembersInAbstractClass { // violation: no concrete members
 *     abstract val i: Int
 *     abstract fun f()
 * }
 *
 * sealed class ScreenState { // violation - no concrete members
 *     data class Success(val data: Int) : ScreenState()
 *     data class Failure(val reason: String) : ScreenState()
 *     data object Empty : ScreenState()
 * }
 * </noncompliant>
 * <compliant>
 * interface Interface {
 *     val i: Int
 *     fun f()
 * }
 *
 * abstract class NonAbstractMembersInAbstractClass {
 *     abstract val i: Int
 *     fun f() {
 *     }
 * }
 *
 * sealed class SealedClass(val x: Int) {
 *     data class Success(val data: Int) : SealedClass(123)
 *     data class Failure(val reason: String) : SealedClass(456)
 *     object Empty : SealedClass(789)
 * }
 *
 * sealed interface SealedInterface {
 *     data class Success(val data: Int) : SealedInterface
 *     data class Failure(val reason: String) : SealedInterface
 *     data object Empty : SealedInterface
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.23.0")
class AbstractClassCanBeInterface(config: Config) :
    Rule(
        config,
        "An abstract class is unnecessary. May be refactored to an interface.",
    ) {

    @Configuration(
        "if sealed classes should be ignored. `sealed class` dispatches virtually while `sealed interface` " +
            "dispatches through an interface table, so projects with heavy sealed hierarchies may prefer to keep " +
            "classes and opt out of this check.",
    )
    private val ignoreSealedClasses: Boolean by config(false)

    override fun visitRegularClass(regularClass: FirRegularClass) {
        check(regularClass)
        super.visitRegularClass(regularClass)
    }

    private fun check(klass: FirRegularClass) {
        if (!shouldCheck(klass)) return
        if (isAnyParentClass(klass)) return

        val members = klass.members()
        when {
            members.isNotEmpty() -> checkMembers(klass, members)

            klass.hasConstructorParameter() ||
                klass.hasNonEmptySecondaryConstructorBody() ||
                klass.containsInternalClass() -> return

            else -> report(Finding(Entity.atName(klass, fileContext), klass.message()))
        }
    }

    private fun FirRegularClass.message(): String = if (isSealed) SEALED_NO_CONCRETE_MEMBER else NO_CONCRETE_MEMBER

    private fun shouldCheck(klass: FirRegularClass): Boolean =
        when {
            klass.isInterface -> false
            klass.isLocal -> false
            klass.hasOnlyPrivateConstructors() -> false
            klass.isSealed -> !ignoreSealedClasses
            else -> klass.isAbstract
        }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.hasOnlyPrivateConstructors(): Boolean {
        val explicitConstructors = declarations.filterIsInstance<FirConstructor>()
            .filter { it.source?.kind is KtRealSourceElementKind }
        val primaryConstructor = explicitConstructors.firstOrNull { it.isPrimary }
        val secondaryConstructors = explicitConstructors.filterNot { it.isPrimary }
        return when (primaryConstructor) {
            null -> secondaryConstructors.isNotEmpty() && secondaryConstructors.all { it.isPrivate }
            else -> primaryConstructor.isPrivate && secondaryConstructors.all { it.isPrivate }
        }
    }

    private fun checkMembers(klass: FirRegularClass, members: List<FirCallableDeclaration>) {
        // treat open members as abstract-like unless they have a non-const backing field
        val (abstractMembers, concreteMembers) = members.partition { member ->
            member.isAbstract || (member.isOpen && member.hasConstOrNoBackingField())
        }

        when {
            abstractMembers.isEmpty() && !hasInheritedMember(klass, isAbstract = true) ->
                return

            abstractMembers.any { it.isInternal || it.isProtected } ||
                klass.hasConstructorParameter() ||
                klass.hasNonEmptySecondaryConstructorBody() ||
                klass.containsInternalClass() -> return

            concreteMembers.isEmpty() && !hasInheritedMember(klass, isAbstract = false) ->
                report(Finding(Entity.atName(klass, fileContext), klass.message()))
        }
    }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.members(): List<FirCallableDeclaration> =
        declarations.filterIsInstance<FirCallableDeclaration>().filter { declaration ->
            when (declaration) {
                is FirConstructor -> false

                is FirProperty -> declaration.source?.kind is KtRealSourceElementKind ||
                    declaration.source?.kind == KtFakeSourceElementKind.PropertyFromParameter

                else -> declaration.source?.kind is KtRealSourceElementKind
            }
        }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.hasConstructorParameter(): Boolean =
        declarations.filterIsInstance<FirConstructor>().any { it.valueParameters.isNotEmpty() }

    // inspecting direct declarations of a source class in the current file
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.hasNonEmptySecondaryConstructorBody(): Boolean =
        declarations.filterIsInstance<FirConstructor>()
            .any { !it.isPrimary && it.body?.statements?.isNotEmpty() == true }

    // kotlin does not allow internal classes within an interface, but allows them within a sealed class
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.containsInternalClass(): Boolean =
        declarations.filterIsInstance<FirRegularClass>().any { it.isInternal }

    private fun hasInheritedMember(klass: FirRegularClass, isAbstract: Boolean): Boolean {
        if (klass.superTypeRefs.none { it.source?.kind is KtRealSourceElementKind }) return false
        val scope = klass.unsubstitutedScope(
            useSiteSession = session,
            scopeSession = fileContext.checkerContext.scopeSession,
            withForcedTypeCalculator = false,
            memberRequiredPhase = null,
        )
        var found = false
        scope.processAllCallables { callable ->
            val ownerClassId = callable.callableId?.classId
            if (
                ownerClassId != StandardClassIds.Any &&
                ownerClassId != klass.symbol.classId &&
                (callable.modality == Modality.ABSTRACT) == isAbstract
            ) {
                found = true
            }
        }
        return found
    }

    private fun isAnyParentClass(klass: FirRegularClass): Boolean =
        klass.superTypeRefs.any { superTypeRef ->
            val coneType = superTypeRef.coneTypeOrNull?.fullyExpandedType(session) ?: return@any false
            coneType.classId != StandardClassIds.Any &&
                coneType.toRegularClassSymbol(session)?.classKind == ClassKind.CLASS
        }

    private fun FirCallableDeclaration.hasConstOrNoBackingField(): Boolean {
        val property = this as? FirProperty ?: return true
        return when (val initializer = property.initializer) {
            null -> true
            is FirLiteralExpression -> true
            is FirPropertyAccessExpression ->
                initializer.explicitReceiver == null &&
                    initializer.calleeReference.toResolvedPropertySymbol()?.isConst == true
            else -> false
        }
    }

    internal companion object {
        const val NO_CONCRETE_MEMBER = "An abstract class without a concrete member can be refactored to an interface."

        const val SEALED_NO_CONCRETE_MEMBER =
            "A sealed class without a concrete member can be refactored to a sealed interface."
    }
}
