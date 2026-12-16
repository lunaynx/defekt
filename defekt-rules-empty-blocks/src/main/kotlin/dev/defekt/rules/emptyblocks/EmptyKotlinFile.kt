package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Reports empty Kotlin (.kt, .kts) files. Empty blocks of code serve no purpose and should be removed.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyKotlinFile(config: Config) : EmptyRule(config) {

    override fun visitFile(file: FirFile) {
        var text = fileContext.text.toString()
        val tree = lightTree
        val packageDirective = tree?.firstChildOfType(tree.root, KtNodeTypes.PACKAGE_DIRECTIVE)
        if (tree != null && packageDirective != null) {
            val start = tree.startOffset(packageDirective).coerceIn(0, text.length)
            val end = tree.endOffset(packageDirective).coerceIn(start, text.length)
            if (end > start) {
                text = text.removeRange(start, end)
            }
        }
        if (text.isBlank()) {
            val entity = if (tree != null && packageDirective != null && tree.textOf(packageDirective).isNotEmpty()) {
                Entity.from(packageDirective, fileContext)
            } else {
                Entity(
                    signature = fileContext.signatureOf(file),
                    location = fileContext.locationOf(0, 0),
                    source = file.source,
                    element = file,
                )
            }
            report(
                Finding(
                    entity,
                    "The empty Kotlin file ${file.name} can be removed.",
                )
            )
        }
    }
}
