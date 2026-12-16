package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Binary expressions are better expressed using an `if` expression than a `when` expression.
 *
 * See [if versus when](https://kotlinlang.org/docs/coding-conventions.html#if-versus-when)
 *
 * <noncompliant>
 * when (x) {
 *     null -> true
 *     else -> false
 * }
 * </noncompliant>
 *
 * <compliant>
 * if (x == null) true else false
 * </compliant>
 */
class UseIfInsteadOfWhen(config: Config) :
    Rule(
        config,
        "Binary expressions are better expressed using an `if` expression than a `when` expression.",
    ) {

    @Configuration("ignores when statements with a variable declaration used in the subject")
    private val ignoreWhenContainingVariableDeclaration: Boolean by config(false)

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)

        val source = whenExpression.source ?: return
        if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.WHEN) return

        if (ignoreWhenContainingVariableDeclaration && whenExpression.hasSubjectVariableDeclaration()) return

        val tree = lightTree
        val isBinaryWhen = if (tree != null) {
            val entries = tree.childrenOfType(source.lighterASTNode, KtNodeTypes.WHEN_ENTRY)
            entries.size == 2 &&
                entries.any { tree.firstChildOfType(it, KtTokens.ELSE_KEYWORD) != null } &&
                entries.none { entry -> tree.childrenOfType(entry, WHEN_CONDITION_TYPES).size > 1 }
        } else {
            whenExpression.branches.size == 2 &&
                whenExpression.branches.any { it.condition is FirElseIfTrueCondition }
        }

        if (isBinaryWhen) {
            report(
                Finding(
                    Entity.from(whenExpression, fileContext),
                    "Prefer using 'if' for binary conditions instead of 'when'.",
                ),
            )
        }
    }

    private fun FirWhenExpression.hasSubjectVariableDeclaration(): Boolean {
        val subjectVarSource = subjectVariable?.source ?: return false
        return subjectVarSource.kind == KtRealSourceElementKind &&
            subjectVarSource.elementType == KtNodeTypes.PROPERTY
    }

    private companion object {
        private val WHEN_CONDITION_TYPES = TokenSet.create(
            KtNodeTypes.WHEN_CONDITION_EXPRESSION,
            KtNodeTypes.WHEN_CONDITION_IN_RANGE,
            KtNodeTypes.WHEN_CONDITION_IS_PATTERN,
        )
    }
}
