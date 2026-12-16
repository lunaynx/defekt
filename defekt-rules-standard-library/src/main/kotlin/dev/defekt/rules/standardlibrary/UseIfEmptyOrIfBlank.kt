package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isArrayOrPrimitiveArray
import dev.defekt.fir.utils.isIfExpression
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule detects `isEmpty` or `isBlank` calls to assign a default value. They can be replaced with `ifEmpty` or
 * `ifBlank` calls.
 *
 * <noncompliant>
 * fun test(list: List<Int>, s: String) {
 *     val a = if (list.isEmpty()) listOf(1) else list
 *     val b = if (list.isNotEmpty()) list else listOf(2)
 *     val c = if (s.isBlank()) "foo" else s
 *     val d = if (s.isNotBlank()) s else "bar"
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun test(list: List<Int>, s: String) {
 *     val a = list.ifEmpty { listOf(1) }
 *     val b = list.ifEmpty { listOf(2) }
 *     val c = s.ifBlank { "foo" }
 *     val d = s.ifBlank { "bar" }
 * }
 * </compliant>
 */
class UseIfEmptyOrIfBlank(config: Config) :
    Rule(
        config,
        "Use `ifEmpty` or `ifBlank` instead of `isEmpty` or `isBlank` to assign a default value."
    ) {

    private val skippedElseIfs = mutableSetOf<FirWhenExpression>()

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        val nestedElseIf = whenExpression.nestedElseIfOrNull()
        if (nestedElseIf != null) {
            val _ = skippedElseIfs.add(nestedElseIf)
        }
        try {
            super.visitWhenExpression(whenExpression)
            if (nestedElseIf == null && whenExpression !in skippedElseIfs) {
                checkIfExpression(whenExpression)
            }
        } finally {
            if (nestedElseIf != null) {
                val _ = skippedElseIfs.remove(nestedElseIf)
            }
        }
    }

    private fun checkIfExpression(whenExpression: FirWhenExpression) {
        if (!whenExpression.isIfExpression) return
        val source = whenExpression.source
        if (source != null && lightTree?.parent(source.lighterASTNode)?.tokenType == KtNodeTypes.ELSE) return
        if (whenExpression.branches.size != 2) return

        val thenBranch = whenExpression.branches[0]
        val elseBranch = whenExpression.branches[1]
        if (elseBranch.condition !is FirElseIfTrueCondition) return

        val (rawCondition, isNegatedCondition) = thenBranch.condition.unwrapNegation()
        val conditionCall = rawCondition as? FirFunctionCall ?: return
        val conditionCalleeName = conditionCall.calleeReference.name.asString()
        if (conditionCalleeName !in conditionFunctionShortNames) return

        val replacement = conditionCall.replacement() ?: return
        val selfBranch = if (isNegatedCondition xor replacement.negativeCondition) thenBranch else elseBranch
        val selfValueExpression = selfBranch.result.statements.singleOrNull() as? FirExpression ?: return

        val explicitReceiver = conditionCall.explicitReceiver
        if (explicitReceiver != null) {
            val receiverText = sourceText(explicitReceiver.unwrapSmartcastExpression()) ?: return
            val selfText = sourceText(selfValueExpression.unwrapSmartcastExpression()) ?: return
            if (selfText != receiverText) return
        } else {
            val unwrappedSelf = selfValueExpression.unwrapSmartcastExpression()
            if (unwrappedSelf !is FirThisReceiverExpression || unwrappedSelf.isImplicit) return
        }

        val message = "This '$conditionCalleeName' call can be replaced with '${replacement.replacementFunctionName}'"
        val targetSource = conditionCall.calleeReference.source ?: conditionCall.source
        if (targetSource != null) {
            report(targetSource, message)
        } else {
            report(conditionCall, message)
        }
    }

    private fun FirWhenExpression.nestedElseIfOrNull(): FirWhenExpression? {
        if (!isIfExpression || branches.size != 2) return null
        val elseBranch = branches[1]
        if (elseBranch.condition !is FirElseIfTrueCondition) return null
        val single = elseBranch.result.statements.singleOrNull() as? FirWhenExpression ?: return null
        return single.takeIf { it.isIfExpression }
    }

    private fun FirExpression.unwrapNegation(): Pair<FirExpression, Boolean> {
        if (this is FirFunctionCall &&
            origin == FirFunctionCallOrigin.Operator &&
            calleeSymbol()?.callableId == booleanNotCallableId
        ) {
            val base = explicitReceiver ?: dispatchReceiver
            if (base != null) {
                return base to true
            }
        }
        return this to false
    }

    private fun FirFunctionCall.replacement(): Replacement? {
        val symbol = calleeSymbol() ?: return null
        if (symbol.resolvedReceiverType?.isArrayOrPrimitiveArray(session) == true) return null
        if (extensionReceiver?.resolvedType?.isArrayOrPrimitiveArray(session) == true) return null
        return replacements[symbol.callableId]
    }

    private fun sourceText(element: FirElement): String? {
        val source = element.source ?: return null
        if (source.kind != KtRealSourceElementKind) return null
        val text = fileContext.text
        val start = source.startOffset.coerceIn(0, text.length)
        val end = source.endOffset.coerceIn(start, text.length)
        return text.substring(start, end)
    }

    private data class Replacement(
        val conditionFunctionId: CallableId,
        val replacementFunctionName: String,
        val negativeCondition: Boolean = false,
    )

    companion object {
        private const val IF_BLANK = "ifBlank"
        private const val IF_EMPTY = "ifEmpty"

        private val booleanNotCallableId = CallableId(StandardClassIds.Boolean, Name.identifier("not"))
        private val isBlankName = Name.identifier("isBlank")
        private val isEmptyName = Name.identifier("isEmpty")
        private val isNotBlankName = Name.identifier("isNotBlank")
        private val isNotEmptyName = Name.identifier("isNotEmpty")

        private val replacements = listOf(
            Replacement(CallableId(StandardClassIds.BASE_TEXT_PACKAGE, isBlankName), IF_BLANK),
            Replacement(CallableId(StandardClassIds.BASE_TEXT_PACKAGE, isEmptyName), IF_EMPTY),
            Replacement(CallableId(StandardClassIds.List, isEmptyName), IF_EMPTY),
            Replacement(CallableId(StandardClassIds.Set, isEmptyName), IF_EMPTY),
            Replacement(CallableId(StandardClassIds.Map, isEmptyName), IF_EMPTY),
            Replacement(CallableId(StandardClassIds.Collection, isEmptyName), IF_EMPTY),
            Replacement(CallableId(StandardClassIds.BASE_TEXT_PACKAGE, isNotBlankName), IF_BLANK, negativeCondition = true),
            Replacement(CallableId(StandardClassIds.BASE_TEXT_PACKAGE, isNotEmptyName), IF_EMPTY, negativeCondition = true),
            Replacement(CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, isNotEmptyName), IF_EMPTY, negativeCondition = true),
            Replacement(CallableId(StandardClassIds.String, isEmptyName), IF_EMPTY),
        ).associateBy { it.conditionFunctionId }

        private val conditionFunctionShortNames = replacements.keys.map { it.callableName.asString() }.toSet()
    }
}
