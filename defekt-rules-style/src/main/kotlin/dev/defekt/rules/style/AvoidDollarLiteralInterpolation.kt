package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.utils.isLocal
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.references.toResolvedPropertySymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.types.ConstantValueKind

/**
 * Reports string interpolation only used to insert a literal dollar sign. In regular strings, the dollar sign
 * can be escaped or expressed with multi-dollar interpolation. In raw strings, multi-dollar interpolation avoids
 * workarounds such as `${'$'}` and `${"$"}`. The rule also reports immutable property references that are statically
 * known to evaluate to a dollar sign and unnecessary interpolation inside strings that already use a multi-dollar
 * prefix.
 *
 * <noncompliant>
 * val regularGreeting = "${'$'}Hello"
 * val rawGreeting = """${"$"}Hello"""
 * val dollar = "$"
 * val amount = """${dollar}amount"""
 * val price = $$"$${'$'}100"
 * </noncompliant>
 *
 * <compliant>
 * val regularGreeting = "\$Hello"
 * val rawGreeting = $$"""$Hello"""
 * val amount = $$"""$amount"""
 * val price = $$"$100"
 * </compliant>
 */
class AvoidDollarLiteralInterpolation(config: Config) :
    Rule(
        config,
        "String interpolation inserts a literal dollar sign instead of expressing it directly.",
    ) {

    private val expressionsBySpan: MutableMap<Pair<Int, Int>, FirExpression> = mutableMapOf()

    override fun preVisit(root: FirFile) {
        expressionsBySpan.clear()
    }

    override fun visitElement(element: FirElement) {
        if (element is FirExpression) {
            val source = element.source
            if (source != null && source.kind is KtRealSourceElementKind) {
                val _ = expressionsBySpan.putIfAbsent(source.startOffset to source.endOffset, element)
            }
        }
        super.visitElement(element)
    }

    override fun postVisit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.STRING_TEMPLATE) {
                checkStringTemplate(tree, node)
            }
        }
    }

    private fun checkStringTemplate(tree: LightTreeContext, template: LighterASTNode) {
        val usesMultiDollar = tree.firstChildOfType(template, KtNodeTypes.STRING_INTERPOLATION_PREFIX)
            ?.let { tree.textOf(it).length > 1 } == true
        val isRawString = tree.firstChildOfType(template, KtTokens.OPEN_QUOTE)
            ?.let { tree.textOf(it) == TRIPLE_QUOTE } == true

        for (child in tree.children(template)) {
            if (
                child.tokenType != KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY &&
                child.tokenType != KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY
            ) {
                continue
            }
            val exprNode = extractInterpolatedExpression(tree, child) ?: continue
            val firExpr = expressionsBySpan[tree.startOffset(exprNode) to tree.endOffset(exprNode)] ?: continue
            if (!firExpr.isStaticallyKnownDollar(emptySet())) continue

            val recommendation = when {
                usesMultiDollar -> "Express it directly using the existing multi-dollar interpolation prefix."
                isRawString -> "Use multi-dollar interpolation to express it directly."
                else -> "Escape it or use multi-dollar interpolation to express it directly."
            }
            report(
                Finding(
                    entity = Entity.from(child, fileContext),
                    message = "Interpolation `${tree.textOf(child)}` inserts a literal dollar sign. $recommendation",
                ),
            )
        }
    }

    private fun extractInterpolatedExpression(tree: LightTreeContext, entry: LighterASTNode): LighterASTNode? =
        when (entry.tokenType) {
            KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY ->
                tree.firstChildOfType(entry, KtNodeTypes.REFERENCE_EXPRESSION)

            KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY ->
                tree.children(entry).firstOrNull { child ->
                    !tree.isWhitespaceOrComment(child) &&
                        child.tokenType != KtTokens.LONG_TEMPLATE_ENTRY_START &&
                        child.tokenType != KtTokens.LONG_TEMPLATE_ENTRY_END
                }

            else -> null
        }

    private fun FirExpression.isStaticallyKnownDollar(visitedProperties: Set<FirPropertySymbol>): Boolean =
        when (this) {
            is FirLiteralExpression ->
                (kind == ConstantValueKind.Char && value == '$') ||
                    (kind == ConstantValueKind.String && value == DOLLAR)

            is FirPropertyAccessExpression ->
                explicitReceiver == null && referencedPropertyEvaluatesToDollar(visitedProperties)

            else -> false
        }

    // fir property symbol is inspected read-only to check initializer, delegate, and custom getter
    @OptIn(SymbolInternals::class)
    private fun FirPropertyAccessExpression.referencedPropertyEvaluatesToDollar(
        visitedProperties: Set<FirPropertySymbol>,
    ): Boolean {
        val symbol = calleeReference.toResolvedPropertySymbol() ?: return false
        if (symbol.isVar) return false
        if (!symbol.isLocal && symbol.modality != Modality.FINAL) return false
        if (symbol in visitedProperties) return false

        val property = symbol.fir
        val initializer = property.initializer ?: return false
        if (property.delegate != null) return false
        if (property.getter?.source?.kind is KtRealSourceElementKind) return false

        return initializer.isStaticallyKnownDollar(visitedProperties + symbol)
    }

    private companion object {
        const val DOLLAR = "$"
        const val TRIPLE_QUOTE = "\"\"\""
    }
}
