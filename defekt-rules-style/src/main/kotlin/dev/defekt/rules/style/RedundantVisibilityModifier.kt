package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.hasAnnotation
import dev.defekt.fir.utils.hasModifier
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.config.AnalysisFlags
import org.jetbrains.kotlin.config.ExplicitApiMode
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule checks for redundant visibility modifiers.
 * One exemption is the
 * [explicit API mode](https://kotlinlang.org/docs/whatsnew14.html#explicit-api-mode-for-library-authors)
 * In this mode, the visibility modifier should be defined explicitly even if it is public.
 * Hence, the rule ignores the visibility modifiers in explicit API mode.
 *
 * The rule also reports `internal` modifiers that have no effect: on members of private or local classes,
 * and on constructors of `internal` classes.
 *
 * <noncompliant>
 * public interface Foo { // public per default
 *
 *     public fun bar() // public per default
 * }
 *
 * internal class Bar internal constructor() // constructor is already effectively internal
 * </noncompliant>
 *
 * <compliant>
 * interface Foo {
 *
 *     fun bar()
 * }
 *
 * internal class Bar()
 * </compliant>
 */
class RedundantVisibilityModifier(config: Config) :
    Rule(config, "Redundant visibility modifiers detected, which can be safely removed.") {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        checkRedundantInternal(regularClass, regularClass.name.asString())
        if (!isExplicitApiModeActive() && !regularClass.isObject && regularClass.hasExplicitPublicModifier()) {
            report(
                Finding(
                    Entity.atName(regularClass, fileContext),
                    "${regularClass.name.asString()} is explicitly marked as public. " +
                        "Public is the default visibility for classes. The public modifier is redundant.",
                )
            )
        }
        enclosingClasses.addLast(regularClass)
        visitElement(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitConstructor(constructor: FirConstructor) {
        val ownerName = enclosingClasses.lastOrNull()?.name?.asString()
        checkRedundantInternal(constructor, ownerName)
        visitElement(constructor)
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        checkRedundantInternal(namedFunction, namedFunction.name.asString())
        if (!isExplicitApiModeActive() &&
            enclosingClasses.isNotEmpty() &&
            namedFunction.hasExplicitPublicModifier() &&
            !namedFunction.isOverride
        ) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "${namedFunction.name.asString()} is explicitly marked as public. " +
                        "Functions are public by default so this modifier is redundant.",
                )
            )
        }
        visitElement(namedFunction)
    }

    override fun visitProperty(property: FirProperty) {
        checkRedundantInternal(property, property.name.asString())
        if (!isExplicitApiModeActive() &&
            enclosingClasses.isNotEmpty() &&
            property.hasExplicitPublicModifier() &&
            !property.isOverride
        ) {
            report(
                Finding(
                    Entity.atName(property, fileContext),
                    "${property.name.asString()} is explicitly marked as public. " +
                        "Properties are public by default so this modifier is redundant.",
                )
            )
        }
        visitElement(property)
    }

    private fun checkRedundantInternal(declaration: FirMemberDeclaration, name: String?) {
        if (!declaration.hasExplicitInternalModifier()) return
        val containingClass = enclosingClasses.lastOrNull() ?: return
        if (containingClass.isLocal || containingClass.isPrivate) {
            report(
                declaration,
                "The `internal` modifier on $name is redundant and should be removed.",
            )
        } else if (declaration is FirConstructor && declaration.isRedundantInternalConstructorOf(containingClass)) {
            report(
                declaration,
                "The `internal` modifier on the constructor of ${containingClass.name.asString()} is redundant " +
                    "because the class is already internal.",
            )
        }
    }

    // a constructor of an internal class cannot be visible outside the module, except @PublishedApi
    private fun FirConstructor.isRedundantInternalConstructorOf(klass: FirRegularClass): Boolean =
        klass.isInternal && !hasAnnotation(PUBLISHED_API_FQ_NAME, session)

    private fun FirMemberDeclaration.hasExplicitPublicModifier(): Boolean {
        val source = source ?: return false
        if (source.kind != KtRealSourceElementKind) return false
        return lightTree?.hasModifier(source.lighterASTNode, KtTokens.PUBLIC_KEYWORD) == true
    }

    private fun FirMemberDeclaration.hasExplicitInternalModifier(): Boolean {
        val source = source ?: return false
        if (source.kind != KtRealSourceElementKind) return false
        return lightTree?.hasModifier(source.lighterASTNode, KtTokens.INTERNAL_KEYWORD) == true
    }

    private fun isExplicitApiModeActive(): Boolean {
        val flag = languageVersionSettings.getFlag(AnalysisFlags.explicitApiMode)
        return flag != ExplicitApiMode.DISABLED
    }

    private companion object {
        const val PUBLISHED_API_FQ_NAME = "kotlin.PublishedApi"
    }
}
