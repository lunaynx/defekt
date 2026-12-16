package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.rules.naming.util.isRealPropertyDeclaration
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * This rule reports a member that has the same name as the containing class or object.
 * This might result in confusion.
 * The member should either be renamed or changed to a constructor.
 * Factory functions that create an instance of the class are exempt from this rule.
 *
 * <noncompliant>
 * class MethodNameEqualsClassName {
 *
 *     fun methodNameEqualsClassName() { }
 * }
 *
 * class PropertyNameEqualsClassName {
 *
 *     val propertyEqualsClassName = 0
 * }
 * </noncompliant>
 *
 * <compliant>
 * class Manager {
 *
 *     companion object {
 *         // factory functions can have the same name as the class
 *         fun manager(): Manager {
 *             return Manager()
 *         }
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class MemberNameEqualsClassName(config: Config) :
    Rule(
        config,
        "A member should not be given the same name as its parent class or object.",
    ) {

    private val classMessage = "A member is named after the class. This might result in confusion. " +
        "Either rename the member or change it to a constructor."
    private val objectMessage = "A member is named after the object. " +
        "This might result in confusion. Please rename the member."

    @Configuration("if overridden functions and properties should be ignored")
    private val ignoreOverridden: Boolean by config(true)

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (!regularClass.isInterface) {
            if (regularClass.isObject) {
                if (!regularClass.isCompanion) {
                    getMisnamedMembers(regularClass, regularClass.name.asString())
                        .forEach { report(Finding(Entity.from(it, fileContext), objectMessage)) }
                }
            } else {
                val className = regularClass.name.asString()
                (getMisnamedMembers(regularClass, className) + getMisnamedCompanionObjectMembers(regularClass))
                    .forEach { report(Finding(Entity.from(it, fileContext), classMessage)) }
            }
        }
        super.visitRegularClass(regularClass)
    }

    // inspect source-declared class members directly without inherited or generated scopes
    @OptIn(DirectDeclarationsAccess::class)
    private fun getMisnamedMembers(klassOrObject: FirRegularClass, targetName: String): Sequence<FirMemberDeclaration> =
        klassOrObject.declarations
            .asSequence()
            .filter { declaration ->
                when (declaration) {
                    is FirNamedFunction -> declaration.source?.kind is KtRealSourceElementKind
                    is FirProperty -> declaration.isRealPropertyDeclaration
                    else -> false
                }
            }
            .filterIsInstance<FirMemberDeclaration>()
            .filterNot { ignoreOverridden && it.isOverride }
            .filter { member ->
                val memberName = when (member) {
                    is FirNamedFunction -> member.name.asString()
                    is FirProperty -> member.name.asString()
                    else -> null
                }
                memberName.equals(targetName, ignoreCase = true)
            }

    // inspect nested companion objects declared directly in this class
    @OptIn(DirectDeclarationsAccess::class)
    private fun getMisnamedCompanionObjectMembers(klass: FirRegularClass): Sequence<FirMemberDeclaration> =
        klass.declarations
            .asSequence()
            .filterIsInstance<FirRegularClass>()
            .filter { it.isCompanion }
            .flatMap { getMisnamedMembers(it, klass.name.asString()) }
            .filterNot { it is FirNamedFunction && isFactoryMethod(it, klass) }

    private fun isFactoryMethod(function: FirNamedFunction, klass: FirRegularClass): Boolean {
        val returnClassId = function.returnTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId ?: return false
        return returnClassId == klass.symbol.classId
    }
}
