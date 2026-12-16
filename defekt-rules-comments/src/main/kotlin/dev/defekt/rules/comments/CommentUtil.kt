package dev.defekt.rules.comments

import dev.defekt.api.DefektFileContext
import dev.defekt.api.Entity
import dev.defekt.api.LightTreeContext
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.kdocFor
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.kdoc.lexer.KDocLexer
import org.jetbrains.kotlin.kdoc.lexer.KDocTokens
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag
import org.jetbrains.kotlin.lexer.KtTokens

internal fun FirMemberDeclaration.hasKDocInPrivateMember(tree: LightTreeContext?): Boolean =
    isPrivate && tree?.kdocFor(this) != null

internal fun LightTreeContext.kdocNodeFor(element: FirElement): LighterASTNode? {
    val source = element.source ?: return null
    if (source.kind != KtRealSourceElementKind) return null
    return kdocNodeForNode(source.lighterASTNode)
}

internal fun LightTreeContext.kdocNodeForNode(node: LighterASTNode): LighterASTNode? {
    firstChildOfType(node, KDocTokens.KDOC)?.let { return it }
    firstChildOfType(node, KtTokens.DOC_COMMENT)?.let { return it }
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

internal fun entityAtPackageOrFirstDecl(
    file: FirFile,
    fileContext: DefektFileContext,
    lightTree: LightTreeContext?,
): Entity {
    val packageNode = lightTree?.firstChildOfType(lightTree.root, KtNodeTypes.PACKAGE_DIRECTIVE)
    if (lightTree != null && packageNode != null && lightTree.textOf(packageNode).isNotEmpty()) {
        return Entity.from(packageNode, fileContext)
    }
    // reading top-level source declarations directly from the current FIR file
    @OptIn(DirectDeclarationsAccess::class)
    val firstDecl = file.declarations.firstOrNull { it.source?.kind == KtRealSourceElementKind }
    if (firstDecl != null) {
        return Entity.from(firstDecl, fileContext)
    }
    return Entity(
        signature = fileContext.signatureOf(file),
        location = fileContext.locationOf(0, 0),
        source = file.source,
        element = file,
    )
}

internal fun kdocDefaultSectionOffsets(rawText: String, baseStartOffset: Int): Pair<Int, Int> {
    val lexer = KDocLexer()
    lexer.start(rawText)

    var sectionStart = -1
    var sectionEnd = -1

    while (lexer.tokenType != null) {
        val tokenType = lexer.tokenType
        val tokenStart = lexer.tokenStart
        val tokenEnd = lexer.tokenEnd
        val tokenText = rawText.substring(tokenStart, tokenEnd)
        lexer.advance()

        if (tokenType == KDocTokens.START) {
            continue
        }
        if (tokenType == KDocTokens.END) {
            break
        }
        if (tokenType == KDocTokens.TAG_NAME &&
            KDocKnownTag.findByTagName(tokenText.removePrefix("@")) == KDocKnownTag.CONSTRUCTOR
        ) {
            break
        }
        if (sectionStart < 0) {
            if (tokenType == TokenType.WHITE_SPACE && tokenText.contains('\n')) {
                continue
            }
            sectionStart = tokenStart
        }
        if (tokenType != TokenType.WHITE_SPACE || !tokenText.contains('\n')) {
            sectionEnd = tokenEnd
        }
    }

    if (sectionStart < 0 || sectionEnd < sectionStart) {
        return baseStartOffset to (baseStartOffset + rawText.length)
    }
    return (baseStartOffset + sectionStart) to (baseStartOffset + sectionEnd)
}

internal fun kdocTagOffsets(rawText: String, baseStartOffset: Int, targetTagName: String): List<Pair<Int, Int>> {
    val lexer = KDocLexer()
    lexer.start(rawText)

    val result = mutableListOf<Pair<Int, Int>>()
    var activeStart = -1
    var activeEnd = -1

    fun flushActive() {
        if (activeStart >= 0 && activeEnd >= activeStart) {
            val _ = result.add((baseStartOffset + activeStart) to (baseStartOffset + activeEnd))
        }
        activeStart = -1
        activeEnd = -1
    }

    while (lexer.tokenType != null) {
        val tokenType = lexer.tokenType
        val tokenStart = lexer.tokenStart
        val tokenEnd = lexer.tokenEnd
        val tokenText = rawText.substring(tokenStart, tokenEnd)
        lexer.advance()

        when (tokenType) {
            KDocTokens.END -> {
                flushActive()
                break
            }
            KDocTokens.TAG_NAME -> {
                flushActive()
                val tagName = tokenText.removePrefix("@")
                if (tagName.equals(targetTagName, ignoreCase = true)) {
                    activeStart = tokenStart
                    activeEnd = tokenEnd
                }
            }
            else -> {
                if (activeStart >= 0 && (tokenType != TokenType.WHITE_SPACE || !tokenText.contains('\n'))) {
                    activeEnd = tokenEnd
                }
            }
        }
    }
    flushActive()
    return result
}
