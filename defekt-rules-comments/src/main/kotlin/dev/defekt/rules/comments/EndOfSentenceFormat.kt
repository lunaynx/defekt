package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.lastArgumentMatchesUrl
import dev.defekt.fir.utils.parseKDoc
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule validates the end of the first sentence of a KDoc comment.
 * It should end with proper punctuation or with a correct URL.
 */
// config property intentionally shares the rule name to preserve YAML configuration compatibility
@Suppress("MemberNameEqualsClassName")
class EndOfSentenceFormat(config: Config) :
    Rule(
        config,
        "The first sentence in a KDoc comment should end with proper punctuation or with a correct URL.",
    ) {

    @Configuration("regular expression which should match the end of the first sentence in the KDoc")
    private val endOfSentenceFormat: Regex by config("""([.?!][ \t\n\r\f<])|([.?!:]$)""") { it.toRegex() }

    private val htmlTag = Regex("^<.+>")
    private val seenKDocOffsets = mutableSetOf<Int>()

    override fun preVisit(root: FirFile) {
        seenKDocOffsets.clear()
    }

    override fun visitElement(element: FirElement) {
        super.visitElement(element)
        val declaration = element as? FirDeclaration ?: return
        if (declaration is FirFile || declaration.source?.kind != KtRealSourceElementKind) return
        val tree = lightTree ?: return
        val kdocNode = tree.kdocNodeFor(declaration) ?: return
        val kdocStart = tree.startOffset(kdocNode)
        if (!seenKDocOffsets.add(kdocStart)) return

        val rawText = tree.textOf(kdocNode)
        val text = parseKDoc(rawText).defaultSection.content
        if (text.isEmpty() || text.startsWithHtmlTag()) {
            return
        }
        if (!endOfSentenceFormat.containsMatchIn(text) && !text.lastArgumentMatchesUrl()) {
            val (sectionStart, sectionEnd) = kdocDefaultSectionOffsets(rawText, kdocStart)
            val entity = Entity(
                signature = fileContext.text.substring(sectionStart, sectionEnd).trim(),
                location = fileContext.locationOf(sectionStart, sectionEnd),
                source = fileContext.sourceElementOf(kdocNode),
            )
            report(
                Finding(
                    entity,
                    "The first sentence of this KDoc does not end with the correct punctuation.",
                )
            )
        }
    }

    private fun String.startsWithHtmlTag(): Boolean = startsWith("<") && contains(htmlTag)
}
