package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.hasFlexibleNullability
import dev.defekt.fir.utils.isLogicalOr
import dev.defekt.fir.utils.isMarkedNullable
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.isNumericLiteral
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.literalValueOrNull
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule detects null or empty checks that can be replaced with `isNullOrEmpty()` call.
 *
 * <noncompliant>
 * fun foo(x: List<Int>?) {
 *     if (x == null || x.isEmpty()) return
 * }
 * fun bar(x: List<Int>?) {
 *     if (x == null || x.count() == 0) return
 * }
 * fun baz(x: List<Int>?) {
 *     if (x == null || x.size == 0) return
 * }
 * </noncompliant>
 *
 * <compliant>
 * if (x.isNullOrEmpty()) return
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseIsNullOrEmpty(config: Config) :
    Rule(
        config,
        "Use `isNullOrEmpty()` call instead of `x == null || x.isEmpty()`."
    ) {

    override fun visitBooleanOperatorExpression(booleanOperatorExpression: FirBooleanOperatorExpression) {
        super.visitBooleanOperatorExpression(booleanOperatorExpression)

        if (!booleanOperatorExpression.isLogicalOr) return
        val left = booleanOperatorExpression.leftOperand as? FirEqualityOperatorCall ?: return
        val right = booleanOperatorExpression.rightOperand

        val nullChecked = left.nullCheckedExpression()?.unwrapSmartcastExpression() ?: return
        val sizeChecked = right.sizeCheckedExpression()?.unwrapSmartcastExpression() ?: return
        if (nullChecked !is FirPropertyAccessExpression || sizeChecked !is FirPropertyAccessExpression) return

        val nullCheckedText = sourceText(nullChecked) ?: return
        val sizeCheckedText = sourceText(sizeChecked) ?: return
        if (nullCheckedText != sizeCheckedText) return

        val expressionText = sourceText(booleanOperatorExpression) ?: return
        val message = "This '$expressionText' can be replaced with 'isNullOrEmpty()' call"
        report(booleanOperatorExpression, message)
    }

    private fun FirEqualityOperatorCall.nullCheckedExpression(): FirExpression? {
        if (operation != FirOperation.EQ) return null
        val args = arguments
        if (args.size != 2) return null
        val candidate = when {
            args[1].isNullLiteral -> args[0]
            args[0].isNullLiteral -> args[1]
            else -> null
        } ?: return null
        val type = candidate.resolvedType
        return candidate.takeIf { type.isMarkedNullable || type.hasFlexibleNullability }
    }

    private fun FirExpression.sizeCheckedExpression(): FirExpression? =
        when (this) {
            is FirFunctionCall -> {
                val receiver = explicitReceiver
                if (receiver != null &&
                    receiver !is FirCheckedSafeCallSubject &&
                    calleeSymbol()?.callableId in emptyCheckFunctions &&
                    receiver.isCollectionOrArrayOrString()
                ) {
                    receiver
                } else {
                    null
                }
            }

            is FirEqualityOperatorCall -> sizeCheckedEqualityExpression()

            else -> null
        }

    private fun FirEqualityOperatorCall.sizeCheckedEqualityExpression(): FirExpression? {
        if (operation != FirOperation.EQ) return null
        val args = arguments
        if (args.size != 2) return null
        return when {
            args[1].isEmptyStringLiteral() -> args[0].takeIf { it.isStringType() }
            args[0].isEmptyStringLiteral() -> args[1].takeIf { it.isStringType() }
            args[1].isZeroLiteral() -> args[0].sizeCheckedEqualToZero()
            args[0].isZeroLiteral() -> args[1].sizeCheckedEqualToZero()
            else -> null
        }
    }

    private fun FirExpression.sizeCheckedEqualToZero(): FirExpression? =
        when (this) {
            is FirFunctionCall -> {
                val receiver = explicitReceiver
                if (receiver != null &&
                    receiver !is FirCheckedSafeCallSubject &&
                    calleeSymbol()?.callableId in countFunctions &&
                    argumentListExpressions().isEmpty() &&
                    receiver.isCollectionOrArrayOrString()
                ) {
                    receiver
                } else {
                    null
                }
            }

            is FirPropertyAccessExpression -> {
                val receiver = explicitReceiver
                if (receiver == null || receiver is FirCheckedSafeCallSubject) {
                    null
                } else {
                    when (calleeReference.name.asString()) {
                        "size" -> receiver.takeIf { it.isCollectionOrArray() }
                        "length" -> receiver.takeIf { it.isStringType() }
                        else -> null
                    }
                }
            }

            else -> null
        }

    private fun FirExpression.isEmptyStringLiteral(): Boolean =
        isStringLiteral && literalValueOrNull == ""

    private fun FirExpression.isZeroLiteral(): Boolean =
        isNumericLiteral && sourceText(this) == "0"

    private fun FirExpression.isCollectionOrArrayOrString(): Boolean {
        val typeClassId = resolvedType.classId ?: return false
        return typeClassId in collectionClasses || typeClassId == arrayClass || typeClassId == stringClass
    }

    private fun FirExpression.isCollectionOrArray(): Boolean {
        val typeClassId = resolvedType.classId ?: return false
        return typeClassId in collectionClasses || typeClassId == arrayClass
    }

    private fun FirExpression.isStringType(): Boolean = resolvedType.classId == stringClass

    private fun sourceText(element: FirElement): String? {
        val source = element.source ?: return null
        if (source.kind != KtRealSourceElementKind) return null
        val text = fileContext.text
        val start = source.startOffset.coerceIn(0, text.length)
        val end = source.endOffset.coerceIn(start, text.length)
        return text.substring(start, end)
    }

    companion object {
        private val collectionClasses = setOf(
            StandardClassIds.List,
            StandardClassIds.Set,
            StandardClassIds.Collection,
            StandardClassIds.Map,
            StandardClassIds.MutableList,
            StandardClassIds.MutableSet,
            StandardClassIds.MutableCollection,
            StandardClassIds.MutableMap,
        )

        private val arrayClass = StandardClassIds.Array

        private val stringClass = StandardClassIds.String

        private val emptyCheckFunctions = run {
            val callableName = Name.identifier("isEmpty")
            collectionClasses.map { CallableId(it, callableName) }.toSet() + setOf(
                CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, callableName),
                CallableId(StandardClassIds.BASE_TEXT_PACKAGE, callableName),
                CallableId(StandardClassIds.String, callableName),
            )
        }

        private val countFunctions = run {
            val callableName = Name.identifier("count")
            setOf(
                CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, callableName),
                CallableId(StandardClassIds.BASE_TEXT_PACKAGE, callableName),
            )
        }
    }
}
