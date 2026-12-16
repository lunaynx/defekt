package dev.defekt.fir.utils

/**
 * Converts a simple path glob pattern (`*` for zero or more characters, `?` for any single character) to a [Regex].
 */
fun String.pathGlobToRegex(): Regex =
    replace(".", "\\.")
        .replace("*", ".*")
        .replace("?", ".")
        .toRegex()

/**
 * Converts a fully-qualified-name glob pattern (`**` across packages, `*` within a segment, `?` for one char)
 * to a [Regex].
 */
fun String.fullyQualifiedNameGlobToRegex(): Regex =
    replace(".", """\.""")
        .replace("**", "//")
        .replace("*", "[^.]*")
        .replace("?", "[^.]")
        .replace("//", """.*(?=\.)""")
        .toRegex()
