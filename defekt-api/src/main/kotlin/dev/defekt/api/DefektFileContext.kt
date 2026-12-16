package dev.defekt.api

import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.KtSourceFile
import org.jetbrains.kotlin.KtSourceFileLinesMapping
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.declarations.FirClassLikeDeclaration
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirTypeAlias
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.toKtLightSourceElement
import java.nio.file.Path

private val multipleWhitespaces = Regex("\\s{2,}")

/**
 * Per-file analysis context exposed to [Rule] implementations during FIR checking.
 */
class DefektFileContext(
    val file: FirFile,
    val session: FirSession,
    val checkerContext: CheckerContext,
    val languageVersionSettings: LanguageVersionSettings,
    val sourceFile: KtSourceFile,
    val linesMapping: KtSourceFileLinesMapping,
    val path: Path,
    val text: CharSequence,
    val lightTree: LightTreeContext?,
) {

    /**
     * Computes a [Location] from a [KtSourceElement].
     */
    fun locationOf(source: KtSourceElement): Location = locationOf(source.startOffset, source.endOffset)

    /**
     * Computes a [Location] from a [LighterASTNode].
     */
    fun locationOf(node: LighterASTNode): Location {
        val tree = lightTree
        val start = tree?.startOffset(node) ?: node.startOffset
        val end = tree?.endOffset(node) ?: node.endOffset
        return locationOf(start, end)
    }

    /**
     * Computes a [Location] from 0-based character offsets [startOffset] and [endOffset].
     */
    fun locationOf(startOffset: Int, endOffset: Int): Location {
        val safeStart = startOffset.coerceIn(0, text.length)
        val safeEnd = endOffset.coerceIn(safeStart, text.length)
        return Location(
            source = offsetToSourceLocation(safeStart),
            endSource = offsetToSourceLocation(safeEnd),
            text = TextLocation(safeStart, safeEnd),
            path = path,
        )
    }

    /**
     * Computes a stable signature string for [element] suitable for baseline matching.
     */
    fun signatureOf(element: FirElement): String =
        when (element) {
            is FirFile -> "${file.packageDirective.packageFqName.asString()}.${file.name}"
            is FirRegularClass -> element.symbol.classId.asFqNameString()
            is FirTypeAlias -> element.symbol.classId.asFqNameString()
            is FirClassLikeDeclaration -> element.symbol.classId.asFqNameString()
            is FirNamedFunction -> element.symbol.callableId.toString()
            is FirProperty -> element.symbol.callableId.toString()
            is FirConstructor -> element.symbol.callableId.toString()
            is FirEnumEntry -> element.symbol.callableId.toString()
            is FirValueParameter -> element.name.asString()
            else -> element.source?.let(::signatureOf) ?: element.javaClass.simpleName
        }.normalizeSignature()

    /**
     * Computes a stable signature string for [source] suitable for baseline matching.
     */
    fun signatureOf(source: KtSourceElement): String {
        val safeStart = source.startOffset.coerceIn(0, text.length)
        val safeEnd = source.endOffset.coerceIn(safeStart, text.length)
        return text.substring(safeStart, safeEnd).normalizeSignature()
    }

    /**
     * Computes a stable signature string for [node] suitable for baseline matching.
     */
    fun signatureOf(node: LighterASTNode): String {
        val raw = lightTree?.textOf(node) ?: run {
            val safeStart = node.startOffset.coerceIn(0, text.length)
            val safeEnd = node.endOffset.coerceIn(safeStart, text.length)
            text.substring(safeStart, safeEnd)
        }
        return raw.normalizeSignature()
    }

    /**
     * Converts a [LighterASTNode] to a [KtSourceElement] when [lightTree] is available.
     */
    fun sourceElementOf(node: LighterASTNode): KtSourceElement? {
        val tree = lightTree ?: return null
        return node.toKtLightSourceElement(
            tree = tree.treeStructure,
            kind = KtRealSourceElementKind,
            startOffset = tree.startOffset(node),
            endOffset = tree.endOffset(node),
        )
    }

    /**
     * Returns the identifier [KtSourceElement] of [declaration] when available, or falls back to its full source.
     */
    fun nameSourceOf(declaration: FirDeclaration): KtSourceElement? {
        val source = declaration.source ?: return null
        val tree = lightTree ?: return source
        val identifierNode = tree.firstChildOfType(source.lighterASTNode, KtTokens.IDENTIFIER) ?: return source
        return sourceElementOf(identifierNode) ?: source
    }

    private fun offsetToSourceLocation(offset: Int): SourceLocation {
        if (text.isEmpty()) {
            return SourceLocation(1, 1)
        }
        val (line, column) = linesMapping.getLineAndColumnByOffset(offset)
        return if (line < 0 || column < 0) {
            SourceLocation(1, 1)
        } else {
            SourceLocation(line + 1, column + 1)
        }
    }

    /**
     * Returns enclosing declaration symbols from [checkerContext] for diagnostics or signature helpers.
     */
    // fir symbols are inspected read-only for metadata
    @OptIn(SymbolInternals::class)
    fun enclosingDeclarations(): List<FirDeclaration> =
        checkerContext.containingDeclarations.map { it.fir }

    private fun String.normalizeSignature(): String =
        replace('\n', ' ').replace('\r', ' ').replace(multipleWhitespaces, " ").trim()
}
