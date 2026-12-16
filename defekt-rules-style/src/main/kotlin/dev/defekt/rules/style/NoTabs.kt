package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports if tabs are used in Kotlin files.
 * According to
 * [Google's Kotlin style guide](https://android.github.io/kotlin-guides/style.html#whitespace-characters)
 * the only whitespace chars that are allowed in a source file are the line terminator sequence
 * and the ASCII horizontal space character (0x20). Strings containing tabs are allowed.
 */
class NoTabs(config: Config) : Rule(config, "Checks if tabs are used in Kotlin files.") {

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (isWhitespace(node) && tree.isTabOutsideRawString(node)) {
                report(node, "Tab character is in use.")
            }
        }
    }

    private fun isWhitespace(node: LighterASTNode): Boolean =
        node.tokenType == KtTokens.WHITE_SPACE || node.tokenType == TokenType.WHITE_SPACE

    private fun LightTreeContext.isTabOutsideRawString(node: LighterASTNode): Boolean {
        if (!textOf(node).contains('\t')) return false
        var current = parent(node)
        while (current != null) {
            when (current.tokenType) {
                KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY -> return true
                KtNodeTypes.STRING_TEMPLATE -> return false
            }
            current = parent(current)
        }
        return true
    }
}
