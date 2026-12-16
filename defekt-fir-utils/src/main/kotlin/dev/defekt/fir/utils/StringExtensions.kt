package dev.defekt.fir.utils

import java.net.URI

private val whitespaceRegex = Regex("\\s+")
private val markdownUrlRegex = run {
    val urlNonCapturingRegex = """(?:(?!\s).)+"""
    val markdownUrlTitleWithBraces = """\([^\(\\\n]*(?:\\.[^\)\\\n]*)*\)"""
    val markdownUrlTitleWithQuotes = """(["'])(?:(?!(?:\1|\\)).)*(?:\\.(?:(?!(?:\1|\\)).)*)*\1"""
    val markdownUrlTitle = """(?:$markdownUrlTitleWithQuotes|$markdownUrlTitleWithBraces)"""
    """\[.+\]\($urlNonCapturingRegex(?:\s+$markdownUrlTitle)?\s*\)[.,]?$""".toRegex()
}
private val kotlinReferenceUrlRegex = """\[[\w|.]*\][.,]?$""".toRegex()

/**
 * Returns `true` if the last whitespace-delimited token of this string is a valid absolute URL.
 */
fun String.lastArgumentMatchesUrl(): Boolean {
    val lastArgument = trimEnd().split(whitespaceRegex).lastOrNull() ?: return false
    if (lastArgument.isEmpty()) return false
    return runCatching {
        URI(lastArgument).toURL().toURI()
    }.isSuccess
}

/**
 * Returns `true` if the trailing segment of this string matches Markdown link syntax (`[label](url)`).
 */
fun String.lastArgumentMatchesMarkdownUrlSyntax(): Boolean =
    trimEnd().contains(markdownUrlRegex)

/**
 * Returns `true` if the trailing segment of this string matches KDoc reference link syntax (`[Symbol]`).
 */
fun String.lastArgumentMatchesKotlinReferenceUrlSyntax(): Boolean =
    trimEnd().contains(kotlinReferenceUrlRegex)
