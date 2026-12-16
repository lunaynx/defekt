package dev.defekt.fir.utils

import dev.defekt.api.LightTreeContext
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.kdoc.lexer.KDocLexer
import org.jetbrains.kotlin.kdoc.lexer.KDocTokens
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Immutable representation of a parsed KDoc comment (`/** ... */`).
 *
 * @property rawText original raw KDoc comment text including delimiters.
 * @property defaultSection primary documentation section preceding any section-starting tags.
 * @property sections all parsed KDoc sections, starting with [defaultSection].
 */
data class ParsedKDoc(
    val rawText: String,
    val defaultSection: KDocSectionModel,
    val sections: List<KDocSectionModel>,
) {
    /**
     * All KDoc tags collected across [sections].
     */
    val tags: List<KDocTagModel> = sections.flatMap { it.tags }

    /**
     * Returns `true` if any tag matches [name] (with or without a leading `@`, case-insensitively).
     */
    fun hasTag(name: String): Boolean {
        val normalized = normalizeTagName(name)
        return tags.any { it.name.equals(normalized, ignoreCase = true) }
    }

    /**
     * Returns all tags matching [name] (with or without a leading `@`, case-insensitively).
     */
    fun findTagsByName(name: String): List<KDocTagModel> {
        val normalized = normalizeTagName(name)
        return tags.filter { it.name.equals(normalized, ignoreCase = true) }
    }

    /**
     * Returns the first tag matching [name] (with or without a leading `@`, case-insensitively), or `null`.
     */
    fun findTagByName(name: String): KDocTagModel? = findTagsByName(name).firstOrNull()
}

/**
 * Immutable representation of a KDoc section (either the default section or a `@constructor` section).
 *
 * @property name section tag name without `@`, or `null` for the default section.
 * @property content trimmed body text of the section before any nested tags.
 * @property tags block tags belonging to this section.
 */
data class KDocSectionModel(
    val name: String?,
    val content: String,
    val tags: List<KDocTagModel>,
)

/**
 * Immutable representation of a single KDoc block tag such as `@param foo description`.
 *
 * @property name tag name without the leading `@`.
 * @property subjectName optional referenced identifier for reference-bearing tags (e.g. `@param`, `@throws`).
 * @property content trimmed descriptive content following the tag name and optional [subjectName].
 * @property knownTag resolved [KDocKnownTag] if recognized by Kotlin, or `null` for custom tags.
 */
data class KDocTagModel(
    val name: String,
    val subjectName: String?,
    val content: String,
    val knownTag: KDocKnownTag?,
)

/**
 * Parses raw KDoc comment text (`/** ... */`) using [KDocLexer] into a [ParsedKDoc] model.
 */
fun parseKDoc(rawText: String): ParsedKDoc {
    val lexer = KDocLexer()
    lexer.start(rawText)

    val sectionBuilders = mutableListOf(MutableSection(name = null))
    var activeTag: MutableTag? = null
    var atLineStart = true

    fun flushActiveTag() {
        val tag = activeTag ?: return
        sectionBuilders.last().tags.add(tag.build())
        activeTag = null
    }

    while (lexer.tokenType != null) {
        val tokenType = lexer.tokenType
        val tokenText = rawText.substring(lexer.tokenStart, lexer.tokenEnd)
        lexer.advance()

        when (tokenType) {
            KDocTokens.START, KDocTokens.END -> {
                atLineStart = true
            }

            KDocTokens.LEADING_ASTERISK -> {
                atLineStart = true
            }

            KDocTokens.TAG_NAME -> {
                val tagName = tokenText.removePrefix("@")
                val knownTag = KDocKnownTag.findByTagName(tagName)
                flushActiveTag()
                if (knownTag == KDocKnownTag.CONSTRUCTOR) {
                    sectionBuilders.add(MutableSection(name = tagName))
                } else {
                    activeTag = MutableTag(name = tagName, knownTag = knownTag)
                }
                atLineStart = false
            }

            TokenType.WHITE_SPACE -> {
                val hasNewline = tokenText.contains('\n')
                val target = activeTag?.buffer ?: sectionBuilders.last().content
                if (hasNewline) {
                    val newlineCount = tokenText.count { it == '\n' }
                    repeat(newlineCount) { target.append('\n') }
                    atLineStart = true
                } else if (!atLineStart) {
                    target.append(tokenText)
                } else if (tokenText.length > 1) {
                    // preserve indentation beyond the single space after `*`
                    target.append(tokenText.substring(1))
                    atLineStart = false
                } else {
                    atLineStart = false
                }
            }

            else -> {
                val target = activeTag?.buffer ?: sectionBuilders.last().content
                target.append(tokenText)
                atLineStart = false
            }
        }
    }

    flushActiveTag()
    val sections = sectionBuilders.map { it.build() }
    return ParsedKDoc(
        rawText = rawText,
        defaultSection = sections.first(),
        sections = sections,
    )
}

/**
 * Returns the parsed KDoc attached to [element], or `null` if [element] has no real source or no KDoc.
 */
fun LightTreeContext.kdocFor(element: FirElement): ParsedKDoc? {
    val source = element.source ?: return null
    if (source.kind != KtRealSourceElementKind) return null
    val node = source.lighterASTNode
    val kdocNode = firstChildOfType(node, KDocTokens.KDOC)
        ?: findPrecedingKDocSibling(node)
        ?: return null
    return parseKDoc(textOf(kdocNode))
}

/**
 * Returns all comment nodes (line comments, block comments, and KDoc comments) in this file.
 */
fun LightTreeContext.comments(): List<LighterASTNode> = commentsIn(root)

/**
 * Returns all KDoc comments in this file paired with their [LighterASTNode].
 */
fun LightTreeContext.allKDocs(): List<Pair<LighterASTNode, ParsedKDoc>> {
    val result = mutableListOf<Pair<LighterASTNode, ParsedKDoc>>()
    walk(root) { node ->
        if (node.tokenType == KDocTokens.KDOC || node.tokenType == KtTokens.DOC_COMMENT) {
            result.add(node to parseKDoc(textOf(node)))
        }
    }
    return result
}

private fun LightTreeContext.findPrecedingKDocSibling(node: LighterASTNode): LighterASTNode? {
    var sibling = previousSibling(node)
    while (sibling != null) {
        val type = sibling.tokenType
        when {
            type == KDocTokens.KDOC || type == KtTokens.DOC_COMMENT -> return sibling
            type == KtTokens.WHITE_SPACE || type == TokenType.WHITE_SPACE -> sibling = previousSibling(sibling)
            else -> return null
        }
    }
    return null
}

private fun normalizeTagName(name: String): String = name.removePrefix("@")

private class MutableSection(val name: String?) {
    val content: StringBuilder = StringBuilder()
    val tags: MutableList<KDocTagModel> = mutableListOf()

    fun build(): KDocSectionModel = KDocSectionModel(
        name = name,
        content = content.toString().cleanKDocText(),
        tags = tags.toList(),
    )
}

private class MutableTag(
    val name: String,
    val knownTag: KDocKnownTag?,
) {
    val buffer: StringBuilder = StringBuilder()

    fun build(): KDocTagModel {
        val raw = buffer.toString().cleanKDocText()
        if (knownTag?.isReferenceRequired == true && raw.isNotEmpty()) {
            val (subject, remainder) = extractSubjectAndContent(raw)
            return KDocTagModel(
                name = name,
                subjectName = subject,
                content = remainder,
                knownTag = knownTag,
            )
        }
        return KDocTagModel(
            name = name,
            subjectName = null,
            content = raw,
            knownTag = knownTag,
        )
    }
}

private fun extractSubjectAndContent(text: String): Pair<String?, String> {
    val trimmed = text.trimStart()
    if (trimmed.isEmpty()) return null to ""
    if (trimmed.startsWith('[')) {
        val closeIndex = trimmed.indexOf(']')
        if (closeIndex > 0) {
            val subject = trimmed.substring(1, closeIndex).trim()
            val rest = trimmed.substring(closeIndex + 1).trim()
            return subject to rest
        }
    }
    val separatorIndex = trimmed.indexOfFirst { it.isWhitespace() }
    return if (separatorIndex < 0) {
        trimmed to ""
    } else {
        val subject = trimmed.substring(0, separatorIndex)
        val rest = trimmed.substring(separatorIndex).trim()
        subject to rest
    }
}

private fun String.cleanKDocText(): String =
    lines()
        .map { it.removePrefix(" ").trimEnd() }
        .dropWhile { it.isBlank() }
        .dropLastWhile { it.isBlank() }
        .joinToString("\n")
