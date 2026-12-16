package dev.defekt.metrics

import dev.defekt.api.DefektFileContext
import dev.defekt.api.LightTreeContext
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.leafNodes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement

/**
 * Counts source lines of code within [node], excluding blank lines, line/block comments, and KDoc.
 */
fun LightTreeContext.linesOfCode(node: LighterASTNode = root): Int =
    leafNodes(node)
        .filter { startOffset(it) < endOffset(it) && !isWhitespaceOrComment(it) }
        .map { lineAndColumn(startOffset(it)).line }
        .distinct()
        .count()

/**
 * Counts source lines of code within this [FirElement] using [lightTree], excluding whitespace and comments.
 */
fun FirElement.linesOfCode(lightTree: LightTreeContext): Int {
    val elementSource = source ?: return 0
    if (elementSource.kind != KtRealSourceElementKind) return 0
    return lightTree.linesOfCode(elementSource.lighterASTNode)
}

/**
 * Counts source lines of code within [element] (defaults to the whole file) in this [DefektFileContext].
 */
fun DefektFileContext.linesOfCode(element: FirElement = file): Int =
    lightTree?.let { element.linesOfCode(it) } ?: 0
