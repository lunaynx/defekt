package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isEnumEntry
import dev.defekt.fir.utils.isInner
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.isTopLevel
import dev.defekt.fir.utils.kdocFor
import dev.defekt.rules.comments.internal.isPublicInherited
import dev.defekt.rules.comments.internal.isPublicNotOverridden
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports public classes, objects and interfaces which do not have the required documentation.
 * Enable this rule if the codebase should have documentation on every public class, interface and object.
 *
 * By default, this rule also searches for nested and inner classes and objects. This default behavior can be changed
 * with the configuration options of this rule.
 */
class UndocumentedPublicClass(config: Config) :
    Rule(config, "Public classes, interfaces and objects require documentation.") {

    @Configuration("if nested classes should be searched")
    private val searchInNestedClass: Boolean by config(true)

    @Configuration("if inner classes should be searched")
    private val searchInInnerClass: Boolean by config(true)

    @Configuration("if inner objects should be searched")
    private val searchInInnerObject: Boolean by config(true)

    @Configuration("if inner interfaces should be searched")
    private val searchInInnerInterface: Boolean by config(true)

    @Configuration("if protected classes should be searched")
    private val searchInProtectedClass: Boolean by config(false)

    @Configuration("whether default companion objects should be exempted")
    private val ignoreDefaultCompanionObject: Boolean by config(false)

    private val enclosingClasses = ArrayDeque<FirClass>()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.source?.kind != KtRealSourceElementKind) {
            super.visitRegularClass(regularClass)
            return
        }

        if (regularClass.isObject) {
            val isNonPublicCompanionWithoutNameOrDisabled = regularClass.isDefaultCompanionObject() &&
                (!regularClass.isPublic || ignoreDefaultCompanionObject)
            if (isNonPublicCompanionWithoutNameOrDisabled || regularClass.isLocal || !searchInInnerObject) {
                return
            }
            reportIfUndocumented(regularClass)
        } else if (requiresDocumentation(regularClass)) {
            reportIfUndocumented(regularClass)
        }

        enclosingClasses.addLast(regularClass)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = enclosingClasses.removeLast()
        }
    }

    private fun requiresDocumentation(regularClass: FirRegularClass): Boolean =
        regularClass.isTopLevel ||
            regularClass.isInnerClass() ||
            regularClass.isNestedClass() ||
            regularClass.isInnerInterface()

    private fun reportIfUndocumented(element: FirRegularClass) {
        if (isPublicAndPublicInherited(element) &&
            !element.isEnumEntry &&
            lightTree?.kdocFor(element) == null
        ) {
            report(
                Finding(
                    Entity.atName(element, fileContext),
                    "${element.name.asString()} is missing required documentation.",
                )
            )
        }
    }

    private fun isPublicAndPublicInherited(element: FirRegularClass): Boolean =
        enclosingClasses.isPublicInherited(searchInProtectedClass) &&
            element.isPublicNotOverridden(searchInProtectedClass)

    private fun FirRegularClass.isDefaultCompanionObject(): Boolean {
        if (!isCompanion || name.asString() != "Companion") return false
        val tree = lightTree ?: return true
        val node = source?.lighterASTNode ?: return true
        // companion objects explicitly named `Companion` are treated as non-default
        val explicitName = tree.firstChildOfType(node, KtTokens.IDENTIFIER)?.let(tree::textOf)
        return explicitName != "Companion"
    }

    private fun FirRegularClass.isNestedClass(): Boolean =
        !isInterface && !isTopLevel && !isInner && searchInNestedClass

    private fun FirRegularClass.isInnerClass(): Boolean =
        !isInterface && isInner && searchInInnerClass

    private fun FirRegularClass.isInnerInterface(): Boolean =
        !isTopLevel && isInterface && searchInInnerInterface
}
