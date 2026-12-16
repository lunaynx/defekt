package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * This rule reports files which do not end with a line separator.
 */
@ActiveByDefault(since = "1.0.0")
class NewLineAtEndOfFile(config: Config) : Rule(config, "Checks whether files end with a line separator.") {

    override fun visitFile(file: FirFile) {
        val text = fileContext.text
        if (text.isNotEmpty() && !text.endsWith('\n')) {
            val endOffset = text.length
            val location = fileContext.locationOf(endOffset, endOffset)
            val entity = Entity(
                signature = fileContext.signatureOf(file),
                location = location,
                source = file.source,
                element = file,
            )
            report(
                Finding(
                    entity = entity,
                    message = "The file ${file.name} is not ending with a new line.",
                )
            )
        }
    }
}
