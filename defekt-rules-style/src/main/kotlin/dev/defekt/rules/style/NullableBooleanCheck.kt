package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isBooleanLiteral
import dev.defekt.fir.utils.isMarkedNullable
import dev.defekt.fir.utils.literalValueOrNull
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Detects nullable boolean checks which use an elvis expression `?:` rather than equals `==`.
 *
 * Per the [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html#nullable-boolean-values-in-conditions)
 * converting a nullable boolean property to non-null in **conditions** should be done via `!= false` or `== true`
 * rather than `?: true` or `?: false` (respectively).
 *
 * By default this rule only reports uses in conditionals (`if`/`while`/`do-while`/`when`).
 * Set [onlyConditionals] to `false` to also report assignments, returns, and other non-conditional uses.
 *
 * <noncompliant>
 * if (value ?: true) { }
 * if (value ?: false) { }
 * </noncompliant>
 *
 * <compliant>
 * if (value != false) { }
 * if (value == true) { }
 * val flag = value ?: true
 * </compliant>
 */
class NullableBooleanCheck(config: Config) :
    Rule(
        config,
        "Nullable boolean check should use `==` rather than `?:`",
    ) {

    @Configuration("Whether to report only elvis expressions used in conditionals")
    private val onlyConditionals: Boolean by config(true)

    override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
        if (elvisExpression.shouldReport()) {
            val rhsIsTrue = elvisExpression.rhs.literalValueOrNull == true
            val messageSuffix = if (rhsIsTrue) {
                "`!= false` rather than `?: true`"
            } else {
                "`== true` rather than `?: false`"
            }
            val text = lightTree?.sourceTextOf(elvisExpression) ?: fileContext.signatureOf(elvisExpression)
            report(
                elvisExpression,
                "The nullable boolean check `$text` should use $messageSuffix",
            )
        }
        visitElement(elvisExpression)
    }

    private fun FirElvisExpression.shouldReport(): Boolean {
        val elvisSource = source ?: return false
        if (elvisSource.kind != KtRealSourceElementKind) return false
        if (!rhs.isBooleanLiteral) return false
        val lhsType = lhs.resolvedType
        if (lhsType.classId != StandardClassIds.Boolean || !lhsType.isMarkedNullable) return false
        return !onlyConditionals || isUsedInCondition()
    }

    private fun FirElvisExpression.isUsedInCondition(): Boolean {
        val tree = lightTree ?: return false
        val startNode = source?.lighterASTNode ?: return false
        var current = startNode
        var parent = tree.parent(current)
        while (parent != null) {
            when (parent.tokenType) {
                KtNodeTypes.CONDITION,
                KtNodeTypes.WHEN_CONDITION_EXPRESSION,
                KtNodeTypes.WHEN_CONDITION_IN_RANGE,
                KtNodeTypes.WHEN_CONDITION_IS_PATTERN,
                -> return true

                KtNodeTypes.WHEN -> return current.tokenType != KtNodeTypes.WHEN_ENTRY

                KtNodeTypes.THEN,
                KtNodeTypes.ELSE,
                KtNodeTypes.BODY,
                KtNodeTypes.WHEN_ENTRY,
                KtNodeTypes.FUN,
                KtNodeTypes.PROPERTY,
                KtNodeTypes.VALUE_PARAMETER,
                KtNodeTypes.CLASS_INITIALIZER,
                KtNodeTypes.FUNCTION_LITERAL,
                -> return false
            }
            current = parent
            parent = tree.parent(current)
        }
        return false
    }
}
