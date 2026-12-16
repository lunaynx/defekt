package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KotlinLexer
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports unnecessary backticks.
 *
 * <noncompliant>
 * class `HelloWorld`
 * </noncompliant>
 *
 * <compliant>
 * class HelloWorld
 * </compliant>
 */
class UnnecessaryBackticks(config: Config) : Rule(config, "Backticks are unnecessary.") {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk(tree.root) { node ->
            if (node.tokenType == KtTokens.IDENTIFIER && hasUnnecessaryBackticks(tree, node)) {
                report(Finding(Entity.from(node, fileContext), "Backticks are unnecessary."))
            }
        }
    }

    private fun hasUnnecessaryBackticks(tree: LightTreeContext, node: LighterASTNode): Boolean {
        val text = tree.textOf(node)
        if (!text.startsWith("`") || !text.endsWith("`") || text.length < 2) return false

        val unquoted = text.drop(1).dropLast(1)
        if (!isSimpleIdentifier(unquoted) || unquoted.isKeyword()) return false

        val shortTemplateEntry = findEnclosingShortTemplateEntry(tree, node)
        return canPlaceAfterSimpleNameEntry(tree, shortTemplateEntry?.let(tree::nextSibling))
    }

    private fun isSimpleIdentifier(text: String): Boolean {
        if (text.isEmpty()) return false
        val lexer = KotlinLexer()
        lexer.start(text)
        return lexer.tokenType == KtTokens.IDENTIFIER && lexer.tokenEnd == text.length
    }

    private fun findEnclosingShortTemplateEntry(tree: LightTreeContext, node: LighterASTNode): LighterASTNode? {
        val parent = tree.parent(node) ?: return null
        if (parent.tokenType == KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY) return parent
        val grandParent = tree.parent(parent) ?: return null
        return grandParent.takeIf { it.tokenType == KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY }
    }

    private fun canPlaceAfterSimpleNameEntry(tree: LightTreeContext, nextSibling: LighterASTNode?): Boolean {
        if (nextSibling == null) return true
        if (nextSibling.tokenType != KtNodeTypes.LITERAL_STRING_TEMPLATE_ENTRY) return true
        val nextText = tree.textOf(nextSibling)
        if (nextText.isEmpty()) return true
        val firstChar = nextText[0]
        return !isSimpleIdentifier("a$firstChar")
    }

    private fun String.isKeyword(): Boolean = this in KEYWORDS || all { it == '_' }

    companion object {
        private val KEYWORDS: Set<String> = KtTokens.KEYWORDS.types.mapTo(mutableSetOf()) { it.toString() }
    }
}
