package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.makeConeTypeDefinitelyNotNullOrNotNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.typeContext
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports unsafe cast to nullable types.
 * `as String?` is unsafed and may be misused as safe cast (`as? String`).
 *
 * <noncompliant>
 * fun foo(a: Any?) {
 *     val x: String? = a as String? // If 'a' is not String, ClassCastException will be thrown.
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(a: Any?) {
 *     val x: String? = a as? String
 * }
 * </compliant>
 */
class CastToNullableType(config: Config) :
    Rule(
        config,
        "Use safe cast instead of unsafe cast to nullable types."
    ) {

    override fun visitTypeOperatorCall(typeOperatorCall: FirTypeOperatorCall) {
        super.visitTypeOperatorCall(typeOperatorCall)

        if (typeOperatorCall.operation != FirOperation.AS) return
        val source = typeOperatorCall.source ?: return
        if (source.kind != KtRealSourceElementKind) return

        val left = typeOperatorCall.argument
        if (left.isNullLiteral) return

        val tree = lightTree ?: return
        val typeRefSource = typeOperatorCall.conversionTypeRef.source ?: return
        val nullableTypeNode = tree.firstChildOfType(typeRefSource.lighterASTNode, KtNodeTypes.NULLABLE_TYPE) ?: return

        val leftType = left.resolvedType.fullyExpandedType(session)
        val targetType = typeOperatorCall.conversionTypeRef.coneTypeOrNull?.fullyExpandedType(session) ?: return
        val castedClassId = targetType.classId ?: return
        val nonNullLeftType = leftType.makeConeTypeDefinitelyNotNullOrNotNull(session.typeContext)
        if (leftType.classId == castedClassId || nonNullLeftType.isSubtypeOf(castedClassId, session)) return

        val nullableTypeText = tree.textOf(nullableTypeNode)
        val innerTypeText = tree.children(nullableTypeNode)
            .firstOrNull { !tree.isWhitespaceOrComment(it) && it.tokenType != KtTokens.QUEST }
            ?.let(tree::textOf)
            ?: nullableTypeText.removeSuffix("?")
        val message = "Use the safe cast ('as? $innerTypeText') instead of 'as $nullableTypeText'."

        val operationNode = tree.firstChildOfType(source.lighterASTNode, KtNodeTypes.OPERATION_REFERENCE)
        if (operationNode != null) {
            report(operationNode, message)
        } else {
            report(typeOperatorCall, message)
        }
    }
}
