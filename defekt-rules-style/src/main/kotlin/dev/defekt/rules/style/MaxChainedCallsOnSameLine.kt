package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Limits the number of chained calls which can be placed on a single line.
 *
 * <noncompliant>
 * a().b().c().d().e().f()
 * </noncompliant>
 *
 * <compliant>
 * a().b().c()
 *     .d().e().f()
 * </compliant>
 */
class MaxChainedCallsOnSameLine(config: Config) :
    Rule(
        config,
        "Chained calls beyond the maximum should be wrapped to a new line.",
    ) {

    @Configuration("maximum chained calls allowed on a single line")
    private val maxChainedCalls: Int by config(defaultValue = 5)

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        val index = collectQualifierIndex(file)
        tree.walk { node ->
            if (isQualifiedExpression(node)) {
                checkQualifiedExpression(tree, node, index)
            }
        }
    }

    private fun checkQualifiedExpression(
        tree: LightTreeContext,
        node: LighterASTNode,
        index: QualifierIndex,
    ) {
        val parent = tree.parent(node)
        // skip if the parent is also a qualified call on the same line to avoid duplicated warnings
        if (parent != null && isQualifiedExpression(parent) && !callOnNewLine(tree, parent)) return
        if (parent != null && isInImportOrPackage(tree, parent)) return

        val chainedCalls = countChainedCalls(tree, node, index) + 1
        if (chainedCalls > maxChainedCalls) {
            report(
                Finding(
                    entity = Entity.from(node, fileContext),
                    message = "$chainedCalls chained calls on a single line; more than $maxChainedCalls calls " +
                        "should be wrapped to a new line.",
                ),
            )
        }
    }

    private fun countChainedCalls(
        tree: LightTreeContext,
        node: LighterASTNode,
        index: QualifierIndex,
    ): Int =
        when {
            isQualifiedExpression(node) -> {
                val (receiver, selector) = qualifiedParts(tree, node) ?: return 0
                when {
                    isPackageOrClassReceiver(tree, node, receiver, selector, index) || callOnNewLine(tree, node) -> 0
                    else -> countChainedCalls(tree, receiver, index) + 1
                }
            }

            isUnaryExpression(node) -> {
                val base = unaryBaseExpression(tree, node) ?: return 0
                countChainedCalls(tree, base, index)
            }

            else -> 0
        }

    private fun isPackageOrClassReceiver(
        tree: LightTreeContext,
        qualifiedNode: LighterASTNode,
        receiver: LighterASTNode,
        selector: LighterASTNode,
        index: QualifierIndex,
    ): Boolean {
        val nodeSpan = tree.startOffset(qualifiedNode) to tree.endOffset(qualifiedNode)
        val selectorSpan = tree.startOffset(selector) to tree.endOffset(selector)
        if (nodeSpan in index.qualifierReceiverAccessSpans || selectorSpan in index.qualifierReceiverAccessSpans) {
            return true
        }
        val receiverStart = tree.startOffset(receiver)
        val receiverEnd = tree.endOffset(receiver)
        return index.resolvedQualifierRanges.any { range ->
            receiverStart >= range.first && receiverEnd <= range.last
        }
    }

    private fun callOnNewLine(tree: LightTreeContext, qualifiedNode: LighterASTNode): Boolean {
        val (receiver, selector) = qualifiedParts(tree, qualifiedNode) ?: return false
        val receiverEndOffset = receiverAnchorEndOffset(tree, receiver)
        val selectorStartOffset = tree.startOffset(selector)
        if (receiverEndOffset >= selectorStartOffset) return false
        return tree.sourceText.subSequence(receiverEndOffset, selectorStartOffset).contains('\n')
    }

    private fun receiverAnchorEndOffset(tree: LightTreeContext, receiver: LighterASTNode): Int {
        val unwrapped = unwrapUnary(tree, receiver)
        val tail = if (isQualifiedExpression(unwrapped)) {
            qualifiedParts(tree, unwrapped)?.second ?: unwrapped
        } else {
            unwrapped
        }
        if (tail.tokenType == KtNodeTypes.CALL_EXPRESSION) {
            val callee = tree.children(tail).firstOrNull { !tree.isWhitespaceOrComment(it) }
            if (callee != null) {
                return tree.endOffset(callee)
            }
        }
        return tree.endOffset(receiver)
    }

    private fun unwrapUnary(tree: LightTreeContext, node: LighterASTNode): LighterASTNode {
        var current = node
        while (isUnaryExpression(current)) {
            current = unaryBaseExpression(tree, current) ?: break
        }
        return current
    }

    private fun qualifiedParts(
        tree: LightTreeContext,
        qualifiedNode: LighterASTNode,
    ): Pair<LighterASTNode, LighterASTNode>? {
        val operands = tree.children(qualifiedNode).filter { child ->
            !tree.isWhitespaceOrComment(child) &&
                child.tokenType != KtTokens.DOT &&
                child.tokenType != KtTokens.SAFE_ACCESS
        }
        if (operands.size < 2) return null
        return operands.first() to operands.last()
    }

    private fun unaryBaseExpression(tree: LightTreeContext, unaryNode: LighterASTNode): LighterASTNode? =
        tree.children(unaryNode).firstOrNull { child ->
            !tree.isWhitespaceOrComment(child) && child.tokenType != KtNodeTypes.OPERATION_REFERENCE
        }

    private fun isInImportOrPackage(tree: LightTreeContext, start: LighterASTNode): Boolean {
        var current: LighterASTNode? = start
        while (current != null) {
            val type = current.tokenType
            if (type == KtNodeTypes.IMPORT_DIRECTIVE || type == KtNodeTypes.PACKAGE_DIRECTIVE) {
                return true
            }
            current = tree.parent(current)
        }
        return false
    }

    private fun isQualifiedExpression(node: LighterASTNode): Boolean =
        node.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION || node.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION

    private fun isUnaryExpression(node: LighterASTNode): Boolean =
        node.tokenType == KtNodeTypes.PREFIX_EXPRESSION || node.tokenType == KtNodeTypes.POSTFIX_EXPRESSION

    private fun collectQualifierIndex(file: FirFile): QualifierIndex {
        val resolvedQualifierRanges = mutableListOf<IntRange>()
        val qualifierReceiverAccessSpans = hashSetOf<Pair<Int, Int>>()

        file.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    val source = element.source
                    if (source != null && source.kind == KtRealSourceElementKind) {
                        when (element) {
                            is FirResolvedQualifier -> {
                                val _ = resolvedQualifierRanges.add(source.startOffset..source.endOffset)
                            }

                            is FirQualifiedAccessExpression -> {
                                val receiver = element.explicitReceiver
                                if (receiver == null || receiver is FirResolvedQualifier) {
                                    val _ = qualifierReceiverAccessSpans.add(source.startOffset to source.endOffset)
                                }
                            }
                        }
                    }
                    element.acceptChildren(this)
                }
            },
        )
        return QualifierIndex(resolvedQualifierRanges, qualifierReceiverAccessSpans)
    }

    private class QualifierIndex(
        val resolvedQualifierRanges: List<IntRange>,
        val qualifierReceiverAccessSpans: Set<Pair<Int, Int>>,
    )
}
