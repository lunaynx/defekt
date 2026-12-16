package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule reports use of the `@deprecated` block tag in KDoc comments. Deprecation must be specified using a
 * `@Deprecated` annotation as adding a `@deprecated` block tag in KDoc comments
 * [has no effect and is not supported](https://kotlinlang.org/docs/kotlin-doc.html#suppress). The `@Deprecated`
 * annotation constructor has dedicated fields for a message and a type (warning, error, etc.). You can also use the
 * `@ReplaceWith` annotation to specify how to solve the deprecation automatically via the IDE.
 *
 * <noncompliant>
 * /**
 *  * This function prints a message followed by a new line.
 *  *
 *  * @deprecated Useless, the Kotlin standard library can already do this. Replace with println.
 *  */
 * fun printThenNewline(what: String) {
 *     // ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * /**
 *  * This function prints a message followed by a new line.
 *  */
 * @@Deprecated("Useless, the Kotlin standard library can already do this.")
 * @@ReplaceWith("println(what)")
 * fun printThenNewline(what: String) {
 *     // ...
 * }
 * </compliant>
 */
class DeprecatedBlockTag(config: Config) :
    Rule(
        config,
        "Do not use the `@deprecated` block tag, which is not supported by KDoc. " +
            "Use the `@Deprecated` annotation instead.",
    ) {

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
        val tagRanges = kdocTagOffsets(rawText, kdocStart, "deprecated")
        for ((tagStart, tagEnd) in tagRanges) {
            val tagEntity = Entity(
                signature = fileContext.text.substring(tagStart, tagEnd).trim(),
                location = fileContext.locationOf(tagStart, tagEnd),
                source = fileContext.sourceElementOf(kdocNode),
            )
            report(
                Finding(
                    Entity.from(declaration, fileContext),
                    "@deprecated tag block does not properly report deprecation in Kotlin, use @Deprecated " +
                        "annotation instead",
                    references = listOf(tagEntity),
                )
            )
        }
    }
}
