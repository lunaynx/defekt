package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.expressions.FirCallableReferenceAccess
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports redundant access to companion object members through an explicit companion qualifier.
 *
 * <noncompliant>
 * class A {
 *     companion object {
 *         fun foo() = 1
 *         val BAZ = 2
 *     }
 * }
 *
 * class AFactory {
 *     companion object Factory {
 *         fun foo() = 1
 *     }
 * }
 *
 * fun test() {
 *     A.Companion.foo()
 *     A.Companion.BAZ
 *     AFactory.Factory.foo()
 * }
 * </noncompliant>
 *
 * <compliant>
 * class A {
 *     companion object {
 *         fun foo() = 1
 *         val BAZ = 2
 *     }
 * }
 *
 * class AFactory {
 *     companion object Factory {
 *         fun foo() = 1
 *     }
 * }
 *
 * fun test() {
 *     A.foo()
 *     A.BAZ
 *     AFactory.foo()
 * }
 * </compliant>
 */
class UnnecessaryCompanionObjectAccess(config: Config) :
    Rule(
        config,
        "Explicit companion object qualifier can be omitted — use the enclosing class name to access companion members."
    ) {

    override fun visitElement(element: FirElement) {
        super.visitElement(element)
        if (element is FirQualifiedAccessExpression) {
            checkExplicitCompanionQualifier(
                element,
                isCallableReference = element is FirCallableReferenceAccess,
            )
        }
    }

    private fun checkExplicitCompanionQualifier(
        expression: FirQualifiedAccessExpression,
        isCallableReference: Boolean,
    ) {
        val tree = lightTree ?: return
        val qualifier = expression.explicitReceiver as? FirResolvedQualifier ?: return
        if (qualifier.resolvedToCompanionObject) return

        val companionSymbol = qualifier.qualifierSymbol as? FirRegularClassSymbol ?: return
        if (!companionSymbol.isCompanion) return

        val companionClassId = companionSymbol.classId
        if (!companionClassId.isNestedClass) return

        val memberSymbol = expression.resolvedCallableSymbol()
        if (memberSymbol is FirConstructorSymbol && memberSymbol.callableId.classId?.outerClassId == companionClassId) {
            return
        }

        val qualifierSource = qualifier.source ?: return
        if (qualifierSource.kind != KtRealSourceElementKind) return
        val qualifierNode = qualifierSource.lighterASTNode
        if (qualifierNode.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION) return

        val (receiverNode, selectorNode) = dotQualifiedParts(tree, qualifierNode) ?: return
        if (tree.textOf(selectorNode) != companionSymbol.name.asString()) return

        val message = if (isCallableReference) {
            "Omit the explicit companion object qualifier for callable references to companion members."
        } else {
            "Omit the explicit companion object qualifier " +
                "(for example use `${tree.textOf(receiverNode)}.<member>`."
        }
        report(Finding(Entity.from(qualifierNode, fileContext), message))
    }

    private fun dotQualifiedParts(tree: LightTreeContext, node: LighterASTNode): Pair<LighterASTNode, LighterASTNode>? {
        val parts = tree.children(node).filter {
            !tree.isWhitespaceOrComment(it) && it.tokenType != KtTokens.DOT
        }
        if (parts.size != 2) return null
        return parts[0] to parts[1]
    }
}
