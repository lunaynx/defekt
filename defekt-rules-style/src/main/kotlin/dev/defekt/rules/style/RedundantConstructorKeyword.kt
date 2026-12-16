package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isCommentNode
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.modifierList
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule checks for redundant constructor keywords.
 *
 * <noncompliant>
 * data class Foo constructor(val foo: Int)
 * </noncompliant>
 *
 * <compliant>
 * data class Foo(val foo: Int)
 *
 * data class Bar private constructor(val bar: String) {
 *     constructor(bar: Int): this("$foo")
 * }
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class RedundantConstructorKeyword(config: Config) : Rule(config, "Redundant `constructor` modifier can be removed.") {

    override fun visitConstructor(constructor: FirConstructor) {
        visitElement(constructor)
        if (!constructor.isPrimary) return
        val tree = lightTree ?: return
        val source = constructor.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val node = source.lighterASTNode
        if (tree.parent(node)?.tokenType != KtNodeTypes.CLASS) return
        if (tree.firstChildOfType(node, KtTokens.CONSTRUCTOR_KEYWORD) == null) return
        if (tree.modifierList(node) != null || tree.hasPreviousComment(node)) return

        val className = constructor.symbol.callableId.className?.shortName()?.asString()
        report(
            constructor,
            "The `constructor` keyword on $className is redundant and should be removed.",
        )
    }

    private fun LightTreeContext.hasPreviousComment(node: LighterASTNode): Boolean {
        if (children(node).takeWhile { it.tokenType != KtTokens.CONSTRUCTOR_KEYWORD }.any(::isCommentNode)) {
            return true
        }
        val parentNode = parent(node) ?: return false
        val siblings = children(parentNode)
        val index = siblings.indexOf(node)
        if (index <= 0) return false
        for (i in (index - 1) downTo 0) {
            val sibling = siblings[i]
            if (!isWhitespaceOrComment(sibling)) break
            if (isCommentNode(sibling)) return true
        }
        return false
    }
}
