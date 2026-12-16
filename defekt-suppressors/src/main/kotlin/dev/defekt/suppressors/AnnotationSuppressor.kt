package dev.defekt.suppressors

import dev.defekt.api.Rule
import dev.defekt.api.Suppressor
import dev.defekt.api.valueOrDefault
import dev.defekt.fir.utils.FirAnnotationExcluder

/**
 * Creates a [Suppressor] that suppresses findings located on or inside declarations (or files via `@file:`)
 * annotated with any pattern listed under `ignoreAnnotated`.
 *
 * Returns `null` when `ignoreAnnotated` is empty or unset.
 */
internal fun annotationSuppressorFactory(rule: Rule): Suppressor? {
    val patterns = rule.config.valueOrDefault("ignoreAnnotated", emptyList<String>())
    if (patterns.isEmpty()) return null
    return Suppressor { finding, context ->
        val element = finding.entity.element ?: return@Suppressor false
        val excluder = FirAnnotationExcluder.fromPatterns(context.session, patterns)
        excluder.shouldExclude(
            element = element,
            file = context.file,
            enclosingDeclarations = context.enclosingDeclarations(),
        )
    }
}
