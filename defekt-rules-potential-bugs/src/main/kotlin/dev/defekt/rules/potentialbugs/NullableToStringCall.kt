package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isNullable
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.types.lowerBoundIfFlexible
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports `toString()` calls with a nullable receiver that may return the string "null".
 *
 * <noncompliant>
 * fun foo(a: Any?): String {
 *     return a.toString()
 * }
 *
 * fun bar(a: Any?): String {
 *     return "$a"
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(a: Any?): String {
 *     return a?.toString() ?: "-"
 * }
 *
 * fun bar(a: Any?): String {
 *     return "${a ?: "-"}"
 * }
 * </compliant>
 */
class NullableToStringCall(config: Config) :
    Rule(
        config,
        "`toString()` on nullable receiver may return the string \"null\"",
    ) {

    private val safeCallSelectors: MutableSet<FirElement> = Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        safeCallSelectors.clear()
    }

    override fun visitSafeCallExpression(safeCallExpression: FirSafeCallExpression) {
        // safe calls never return the string "null", even when an unresolved receiver binds to Any?.toString()
        val _ = safeCallSelectors.add(safeCallExpression.selector)
        super.visitSafeCallExpression(safeCallExpression)
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall !in safeCallSelectors && functionCall.calleeSymbol()?.callableId == toString) {
            val text = lightTree?.sourceTextOf(functionCall) ?: "toString()"
            report(functionCall, "This call '$text' may return the string \"null\".")
        }
        super.visitFunctionCall(functionCall)
    }

    override fun visitStringConcatenationCall(stringConcatenationCall: FirStringConcatenationCall) {
        val tree = lightTree
        for (entry in stringConcatenationCall.argumentList.arguments) {
            if (entry.hasNullableNonPlatformType()) {
                val templateEntryNode = tree?.findStringTemplateEntryNode(entry)
                if (templateEntryNode != null) {
                    val text = tree.textOf(templateEntryNode)
                    report(templateEntryNode, "This call '$text' may return the string \"null\".")
                } else {
                    val text = tree?.sourceTextOf(entry) ?: entry.toString()
                    report(entry, "This call '$text' may return the string \"null\".")
                }
            }
        }
        super.visitStringConcatenationCall(stringConcatenationCall)
    }

    private fun FirExpression.hasNullableNonPlatformType(): Boolean {
        if (this is FirSafeCallExpression) {
            // a safe call on a smart-cast non-null receiver with a non-null selector cannot evaluate to null
            return receiver.hasNullableNonPlatformType() ||
                (selector as? FirExpression)?.hasNullableNonPlatformType() == true
        }
        return resolvedType.lowerBoundIfFlexible().isNullable(session)
    }

    private fun LightTreeContext.findStringTemplateEntryNode(expression: FirExpression): LighterASTNode? {
        val source = expression.source ?: return null
        if (source.kind != KtRealSourceElementKind) return null
        var current: LighterASTNode? = source.lighterASTNode
        while (current != null) {
            val tokenType = current.tokenType
            if (tokenType == KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY ||
                tokenType == KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY
            ) {
                return current
            }
            if (tokenType == KtNodeTypes.STRING_TEMPLATE) {
                return null
            }
            current = parent(current)
        }
        return null
    }

    companion object {
        val toString: CallableId = CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("toString"))
    }
}
