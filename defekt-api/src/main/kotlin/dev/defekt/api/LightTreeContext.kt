package dev.defekt.api

import org.jetbrains.kotlin.KtSourceFileLinesMapping
import org.jetbrains.kotlin.com.intellij.lang.FCTSBackedLighterAST
import org.jetbrains.kotlin.com.intellij.lang.LighterAST
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.impl.source.CharTableImpl
import org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.LightTreeUtil
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.com.intellij.util.diff.FlyweightCapableTreeStructure
import org.jetbrains.kotlin.util.getChildren
import org.jetbrains.kotlin.util.getPreviousSibling

/**
 * Provides syntax-level access to a file's LightTree CST alongside its raw text and line mapping.
 */
class LightTreeContext(
    val treeStructure: FlyweightCapableTreeStructure<LighterASTNode>,
    val root: LighterASTNode,
    val sourceText: CharSequence,
    val linesMapping: KtSourceFileLinesMapping,
) {

    /**
     * [LighterAST] view backed by [treeStructure] for use with [LightTreeUtil].
     */
    val lighterAst: LighterAST by lazy {
        FCTSBackedLighterAST(CharTableImpl(), treeStructure)
    }

    /**
     * Returns all direct child nodes of [node].
     */
    fun children(node: LighterASTNode): List<LighterASTNode> = node.getChildren(treeStructure)

    /**
     * Returns the first direct child of [node] with token type [type], or `null` if absent.
     */
    fun firstChildOfType(node: LighterASTNode, type: IElementType): LighterASTNode? =
        LightTreeUtil.firstChildOfType(lighterAst, node, type)

    /**
     * Returns the first direct child of [node] matching [types], or `null` if absent.
     */
    fun firstChildOfType(node: LighterASTNode, types: TokenSet): LighterASTNode? =
        LightTreeUtil.firstChildOfType(lighterAst, node, types)

    /**
     * Returns all direct children of [node] with token type [type].
     */
    fun childrenOfType(node: LighterASTNode, type: IElementType): List<LighterASTNode> =
        LightTreeUtil.getChildrenOfType(lighterAst, node, type)

    /**
     * Returns all direct children of [node] matching [types].
     */
    fun childrenOfType(node: LighterASTNode, types: TokenSet): List<LighterASTNode> =
        LightTreeUtil.getChildrenOfType(lighterAst, node, types)

    /**
     * Returns the parent node of [node], or `null` if [node] is the root.
     */
    fun parent(node: LighterASTNode): LighterASTNode? = treeStructure.getParent(node)

    /**
     * Returns the immediately preceding sibling of [node], or `null` if none exists.
     */
    fun previousSibling(node: LighterASTNode): LighterASTNode? = node.getPreviousSibling(treeStructure)

    /**
     * Returns the immediately following sibling of [node], or `null` if none exists.
     */
    fun nextSibling(node: LighterASTNode): LighterASTNode? {
        val parentNode = parent(node) ?: return null
        val siblings = children(parentNode)
        val index = siblings.indexOf(node)
        return if (index >= 0 && index + 1 < siblings.size) siblings[index + 1] else null
    }

    /**
     * Returns the source text slice covered by [node].
     */
    fun textOf(node: LighterASTNode): String {
        val start = startOffset(node).coerceIn(0, sourceText.length)
        val end = endOffset(node).coerceIn(start, sourceText.length)
        return sourceText.substring(start, end)
    }

    /**
     * Returns the 0-based inclusive start offset of [node] in [sourceText].
     */
    fun startOffset(node: LighterASTNode): Int = treeStructure.getStartOffset(node)

    /**
     * Returns the 0-based exclusive end offset of [node] in [sourceText].
     */
    fun endOffset(node: LighterASTNode): Int = treeStructure.getEndOffset(node)

    /**
     * Converts a 0-based character [offset] into a 1-based [SourceLocation].
     */
    fun lineAndColumn(offset: Int): SourceLocation {
        if (sourceText.isEmpty()) {
            return SourceLocation(1, 1)
        }
        val clamped = offset.coerceIn(0, sourceText.length)
        val (line, column) = linesMapping.getLineAndColumnByOffset(clamped)
        return if (line < 0 || column < 0) {
            SourceLocation(1, 1)
        } else {
            SourceLocation(line + 1, column + 1)
        }
    }

    /**
     * Walks the LightTree rooted at [startNode] in pre-order, invoking [visitor] on each node.
     */
    fun walk(startNode: LighterASTNode = root, visitor: (LighterASTNode) -> Unit) {
        val stack = ArrayDeque<LighterASTNode>()
        stack.addLast(startNode)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            visitor(current)
            val nodeChildren = children(current)
            for (index in nodeChildren.indices.reversed()) {
                stack.addLast(nodeChildren[index])
            }
        }
    }
}
