package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.modifierList
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports `abstract` modifiers which are unnecessary and can be removed.
 *
 * <noncompliant>
 * abstract interface Foo { // abstract keyword not needed
 *
 *     abstract fun x() // abstract keyword not needed
 *     abstract var y: Int // abstract keyword not needed
 * }
 * </noncompliant>
 *
 * <compliant>
 * interface Foo {
 *
 *     fun x()
 *     var y: Int
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class OptionalAbstractKeyword(config: Config) :
    Rule(
        config,
        "Unnecessary abstract modifier in interface detected. " +
            "This abstract modifier is unnecessary and thus can be removed.",
    ) {

    // direct class declarations are inspected read-only to check explicit abstract keywords
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isInterface) {
            handleAbstractKeyword(regularClass)
            regularClass.declarations
                .filter { it is FirProperty || it is FirNamedFunction }
                .forEach(::handleAbstractKeyword)
        }
        visitElement(regularClass)
    }

    private fun handleAbstractKeyword(declaration: FirDeclaration) {
        val tree = lightTree ?: return
        val source = declaration.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val modifiers = tree.modifierList(source.lighterASTNode) ?: return
        val abstractNode = tree.firstChildOfType(modifiers, KtTokens.ABSTRACT_KEYWORD) ?: return
        report(abstractNode, "The abstract keyword on this declaration is unnecessary.")
    }
}
