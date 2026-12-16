package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule reports unnecessary super types. Inheriting from `Any` or `Object` is unnecessary and should simply be
 * removed.
 *
 * <noncompliant>
 * class A : Any()
 * class B : Object()
 * </noncompliant>
 */
@ActiveByDefault(since = "1.2.0")
class UnnecessaryInheritance(config: Config) : Rule(config, "The extended super type is unnecessary.") {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        checkClass(regularClass)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        super.visitAnonymousObject(anonymousObject)
        checkClass(anonymousObject)
    }

    private fun checkClass(klass: FirClass) {
        val tree = lightTree ?: return
        val source = klass.source ?: return
        if (source.kind != KtRealSourceElementKind) return

        val superTypeList = tree.firstChildOfType(source.lighterASTNode, KtNodeTypes.SUPER_TYPE_LIST) ?: return
        for (entry in tree.children(superTypeList)) {
            if (entry.tokenType !in SUPER_TYPE_ENTRY_TYPES) continue
            when (tree.textOf(entry)) {
                "Any()" -> report(Finding(Entity.atName(klass, fileContext), "Unnecessary inheritance of 'Any'."))
                "Object()" -> report(Finding(Entity.atName(klass, fileContext), "Unnecessary inheritance of 'Object'."))
            }
        }
    }

    companion object {
        private val SUPER_TYPE_ENTRY_TYPES = setOf(
            KtNodeTypes.SUPER_TYPE_CALL_ENTRY,
            KtNodeTypes.SUPER_TYPE_ENTRY,
            KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY,
        )
    }
}
