package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.hasModifier
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isEnumClass
import dev.defekt.fir.utils.isEnumEntry
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isTopLevel
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Nested classes inherit their visibility from the parent class
 * and are often used to implement functionality local to the class it is nested in.
 * These nested classes can't have a higher visibility than their parent.
 * However, the visibility can be further restricted by using a private modifier for instance.
 * In internal classes the _explicit_ public modifier for nested classes is misleading and thus unnecessary,
 * because the nested class still has an internal visibility.
 *
 * <noncompliant>
 * internal class Outer {
 *     // explicit public modifier still results in an internal nested class
 *     public class Nested
 * }
 * </noncompliant>
 *
 * <compliant>
 * internal class Outer {
 *     class Nested1
 *     internal class Nested2
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class NestedClassesVisibility(config: Config) :
    Rule(config, "The explicit public modifier still results in an internal nested class.") {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (!regularClass.isInterface && regularClass.isTopLevel && regularClass.isInternal) {
            checkDeclarations(regularClass)
        }
    }

    // direct source declarations are inspected read-only to check immediate nested types
    @OptIn(DirectDeclarationsAccess::class)
    private fun checkDeclarations(klass: FirRegularClass) {
        val tree = lightTree ?: return
        klass.declarations
            .filterIsInstance<FirRegularClass>()
            .filter { nested ->
                val source = nested.source
                source != null &&
                    source.kind == KtRealSourceElementKind &&
                    tree.hasModifier(source.lighterASTNode, KtTokens.PUBLIC_KEYWORD) &&
                    !nested.isEnumClass &&
                    !nested.isEnumEntry &&
                    !nested.isCompanion
            }
            .forEach { report(it, description) }
    }
}
