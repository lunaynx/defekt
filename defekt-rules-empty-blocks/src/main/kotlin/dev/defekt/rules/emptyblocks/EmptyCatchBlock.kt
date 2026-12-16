package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.config
import dev.defekt.fir.utils.isAllowedExceptionName
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports empty `catch` blocks. Empty catch blocks indicate that an exception is ignored and not handled.
 * In case exceptions are ignored intentionally, this should be made explicit
 * by using the specified names in the `allowedExceptionNameRegex`.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyCatchBlock(config: Config) :
    EmptyRule(
        config = config,
        description =
        "Empty catch block detected. " +
            "Empty catch blocks indicate that an exception is ignored and not handled.",
        findingMessage =
        "Empty catch block detected. If the exception can be safely ignored, " +
            "name the exception according to one of the exemptions as per the configuration of this rule.",
    ) {

    @Configuration("ignores exception types which match this regex")
    private val allowedExceptionNameRegex: Regex by config("_|(ignore|expected).*") { it.toRegex() }

    init {
        // compile regex eagerly so invalid patterns fail fast with PatternSyntaxException
        val _ = allowedExceptionNameRegex
    }

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        super.visitTryExpression(tryExpression)
        for (catchClause in tryExpression.catches) {
            if (catchClause.matchesAllowedExceptionName(allowedExceptionNameRegex)) {
                continue
            }
            checkBlock(catchClause.block)
        }
    }

    private fun FirCatch.matchesAllowedExceptionName(regex: Regex): Boolean {
        if (isAllowedExceptionName(regex)) return true
        // FIR stores unnamed `_` catch parameters as special name `<unused var>`
        val sourceName = lightTree?.let { tree ->
            val paramNode = parameter.source?.lighterASTNode ?: return@let null
            tree.firstChildOfType(paramNode, KtTokens.IDENTIFIER)?.let(tree::textOf)
        }
        return if (sourceName != null) {
            sourceName.matches(regex)
        } else {
            parameter.name.isSpecial && "_".matches(regex)
        }
    }
}
