package dev.defekt.fir.utils

import dev.defekt.api.LightTreeContext
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.kdoc.lexer.KDocTokens
import org.jetbrains.kotlin.lexer.KtTokens

private val COMMENT_TOKENS: TokenSet = TokenSet.orSet(
    KtTokens.COMMENTS,
    TokenSet.create(KDocTokens.KDOC, KtTokens.DOC_COMMENT, KtTokens.EOL_COMMENT, KtTokens.BLOCK_COMMENT),
)

private val WHITESPACE_AND_COMMENT_TOKENS: TokenSet = TokenSet.orSet(
    COMMENT_TOKENS,
    TokenSet.create(KtTokens.WHITE_SPACE, TokenType.WHITE_SPACE),
)

/**
 * Returns the `MODIFIER_LIST` child of [node], or `null` if absent.
 */
fun LightTreeContext.modifierList(node: LighterASTNode): LighterASTNode? =
    firstChildOfType(node, KtNodeTypes.MODIFIER_LIST)

/**
 * Returns `true` if [node] has a modifier token of type [tokenType] in its `MODIFIER_LIST`.
 */
fun LightTreeContext.hasModifier(node: LighterASTNode, tokenType: IElementType): Boolean {
    val modifiers = modifierList(node) ?: return false
    return firstChildOfType(modifiers, tokenType) != null
}

/**
 * Returns the explicit visibility modifier token of [node] (`public`, `private`, `protected`, or `internal`),
 * or `null` if none is declared explicitly.
 */
fun LightTreeContext.visibilityModifier(node: LighterASTNode): IElementType? {
    val modifiers = modifierList(node) ?: return null
    return firstChildOfType(modifiers, KtTokens.VISIBILITY_MODIFIERS)?.tokenType
}

/**
 * Returns `true` if [node] is a comment or KDoc token.
 */
fun LightTreeContext.isCommentNode(node: LighterASTNode): Boolean =
    COMMENT_TOKENS.contains(node.tokenType)

/**
 * Returns `true` if [node] is whitespace, a comment, or a KDoc token.
 */
fun LightTreeContext.isWhitespaceOrComment(node: LighterASTNode): Boolean =
    WHITESPACE_AND_COMMENT_TOKENS.contains(node.tokenType)

/**
 * Returns all comment nodes (line, block, and KDoc) within the subtree rooted at [node].
 */
fun LightTreeContext.commentsIn(node: LighterASTNode): List<LighterASTNode> {
    val result = mutableListOf<LighterASTNode>()
    walk(node) { current ->
        if (isCommentNode(current)) {
            result.add(current)
        }
    }
    return result
}

/**
 * Returns `true` if the subtree rooted at [node] contains any comment or KDoc node.
 */
fun LightTreeContext.hasComments(node: LighterASTNode): Boolean {
    var found = false
    walk(node) { current ->
        if (!found && isCommentNode(current)) {
            found = true
        }
    }
    return found
}

/**
 * Returns a lazy sequence of all leaf nodes (nodes without children) in pre-order under [node].
 */
fun LightTreeContext.leafNodes(node: LighterASTNode): Sequence<LighterASTNode> = sequence {
    val stack = ArrayDeque<LighterASTNode>()
    stack.addLast(node)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val nodeChildren = children(current)
        if (nodeChildren.isEmpty()) {
            yield(current)
        } else {
            for (index in nodeChildren.indices.reversed()) {
                stack.addLast(nodeChildren[index])
            }
        }
    }
}

/**
 * Returns the source text of [node] with all comments and KDoc tokens omitted.
 */
fun LightTreeContext.textWithoutComments(node: LighterASTNode): String {
    val builder = StringBuilder()
    val stack = ArrayDeque<LighterASTNode>()
    stack.addLast(node)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        if (isCommentNode(current)) continue
        val nodeChildren = children(current)
        if (nodeChildren.isEmpty()) {
            builder.append(textOf(current))
        } else {
            for (index in nodeChildren.indices.reversed()) {
                stack.addLast(nodeChildren[index])
            }
        }
    }
    return builder.toString()
}

/**
 * Returns the 1-based inclusive line range spanned by [node].
 */
fun LightTreeContext.lineRange(node: LighterASTNode): IntRange {
    val startLine = lineAndColumn(startOffset(node)).line
    val endOffsetValue = endOffset(node)
    val endLine = if (endOffsetValue > startOffset(node)) {
        lineAndColumn(endOffsetValue - 1).line
    } else {
        startLine
    }
    return startLine..maxOf(startLine, endLine)
}

/**
 * Returns the raw source text of [element] when it has a real source node, or `null` otherwise.
 */
fun LightTreeContext.sourceTextOf(element: FirElement): String? {
    val source = element.source ?: return null
    if (source.kind != KtRealSourceElementKind) return null
    return textOf(source.lighterASTNode)
}
