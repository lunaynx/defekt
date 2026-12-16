package dev.defekt.generator.collection

import org.jetbrains.kotlin.lexer.KtTokens.FALSE_KEYWORD
import org.jetbrains.kotlin.lexer.KtTokens.TRUE_KEYWORD

/**
 * Parses [maybeLiteral] as a String, Boolean, or Int [DefaultValue], or returns `null` if not a literal.
 */
fun createDefaultValueIfLiteral(maybeLiteral: String): DefaultValue? = maybeLiteral.toDefaultValueIfLiteral()

private fun String.toDefaultValueIfLiteral(): DefaultValue? =
    when {
        isStringLiteral() -> DefaultValue.of(withoutQuotes())
        isBooleanLiteral() -> DefaultValue.of(toBoolean())
        isIntegerLiteral() -> DefaultValue.of(withoutUnderscores().toInt())
        else -> null
    }

private fun String.withoutUnderscores(): String = replace("_", "")
private fun String.isStringLiteral(): Boolean = length > 1 && startsWith(QUOTES) && endsWith(QUOTES)
private fun String.isBooleanLiteral(): Boolean = this == TRUE_KEYWORD.value || this == FALSE_KEYWORD.value
private fun String.isIntegerLiteral(): Boolean = withoutUnderscores().toIntOrNull() != null

private const val QUOTES = "\""
