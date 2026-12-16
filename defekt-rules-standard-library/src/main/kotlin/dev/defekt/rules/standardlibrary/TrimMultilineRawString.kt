package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.hasModifier
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * All the Raw strings that have more than one line should be followed by `trimMargin()` or `trimIndent()`.
 *
 * <noncompliant>
 * """
 *   Hello World!
 *   How are you?
 * """
 * </noncompliant>
 *
 * <compliant>
 * """
 *     |  Hello World!
 *     |  How are you?
 * """.trimMargin()
 *
 * """
 *     Hello World!
 *     How are you?
 * """.trimIndent()
 *
 * """Hello World! How are you?"""
 * </compliant>
 */
class TrimMultilineRawString(config: Config) :
    Rule(config, "Multiline raw strings should be followed by `trimMargin()` or `trimIndent()`.") {

    @Configuration("allows to provide a list of multiline string trimming methods")
    private val trimmingMethods: List<String> by config(listOf("trimIndent", "trimMargin"))

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE &&
                tree.isRawStringWithLineBreak(node) &&
                !tree.isTrimmed(node, trimmingMethods) &&
                !tree.isExpectedAsConstant(node)
            ) {
                report(
                    node,
                    "Multiline raw strings should be followed by `trimMargin()` or `trimIndent()`",
                )
            }
        }
    }
}

internal fun LightTreeContext.isRawStringWithLineBreak(node: LighterASTNode): Boolean {
    val openQuote = firstChildOfType(node, KtTokens.OPEN_QUOTE) ?: return false
    if (textOf(openQuote) == "\"") return false
    return children(node).any {
        it.tokenType == KtNodeTypes.LITERAL_STRING_TEMPLATE_ENTRY && "\n" in textOf(it)
    }
}

internal fun LightTreeContext.isTrimmed(node: LighterASTNode, trimmingMethods: List<String>): Boolean {
    val parent = parent(node) ?: return false
    if (parent.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
        parent.tokenType != KtNodeTypes.SAFE_ACCESS_EXPRESSION
    ) {
        return false
    }
    val nonTrivia = children(parent).filterNot { isWhitespaceOrComment(it) }
    if (nonTrivia.firstOrNull() != node) return false
    val selector = nonTrivia.lastOrNull() ?: return false
    if (selector.tokenType != KtNodeTypes.CALL_EXPRESSION) return false
    val callee = firstChildOfType(selector, KtNodeTypes.REFERENCE_EXPRESSION) ?: return false
    return textOf(callee) in trimmingMethods
}

private fun LightTreeContext.isExpectedAsConstant(node: LighterASTNode): Boolean {
    var expression = node
    while (true) {
        val parentNode = parent(expression) ?: break
        if (parentNode.tokenType == KtNodeTypes.PARENTHESIZED) {
            expression = parentNode
        } else {
            break
        }
    }

    val parent = parent(expression) ?: return false
    if (parent.tokenType == KtNodeTypes.PROPERTY &&
        hasModifier(parent, KtTokens.CONST_KEYWORD) &&
        isAfterEquals(parent, expression)
    ) {
        return true
    }

    if (parent.tokenType == KtNodeTypes.VALUE_ARGUMENT) {
        val argList = parent(parent)
        if (argList?.tokenType == KtNodeTypes.VALUE_ARGUMENT_LIST &&
            parent(argList)?.tokenType == KtNodeTypes.ANNOTATION_ENTRY
        ) {
            return true
        }
    }

    if (parent.tokenType == KtNodeTypes.VALUE_PARAMETER && isAfterEquals(parent, expression)) {
        val paramList = parent(parent)
        val ctor = paramList?.takeIf { it.tokenType == KtNodeTypes.VALUE_PARAMETER_LIST }?.let(::parent)
        val clazz = ctor?.takeIf { it.tokenType == KtNodeTypes.PRIMARY_CONSTRUCTOR }?.let(::parent)
        if (clazz?.tokenType == KtNodeTypes.CLASS && hasModifier(clazz, KtTokens.ANNOTATION_KEYWORD)) {
            return true
        }
    }

    return false
}

private fun LightTreeContext.isAfterEquals(container: LighterASTNode, child: LighterASTNode): Boolean {
    val siblings = children(container)
    val eqIndex = siblings.indexOfFirst { it.tokenType == KtTokens.EQ }
    val childIndex = siblings.indexOf(child)
    return eqIndex >= 0 && childIndex > eqIndex
}
