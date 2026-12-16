package dev.defekt.suppressors

import dev.defekt.api.Rule
import dev.defekt.api.Suppressor
import dev.defekt.api.valueOrDefault
import dev.defekt.fir.utils.FirFunctionMatcher
import dev.defekt.fir.utils.findEnclosingElements
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

/**
 * Creates a [Suppressor] that suppresses findings located on or inside any function definition matching
 * a signature listed under `ignoreFunction`.
 *
 * Returns `null` when `ignoreFunction` is empty or unset.
 */
internal fun functionSuppressorFactory(rule: Rule): Suppressor? {
    val functionMatchers = rule.config.valueOrDefault("ignoreFunction", emptyList<String>())
        .map(FirFunctionMatcher::fromFunctionSignature)
    if (functionMatchers.isEmpty()) return null
    return Suppressor { finding, context ->
        val element = finding.entity.element ?: return@Suppressor false
        val candidates = buildList {
            if (element is FirNamedFunction) add(element)
            for (enclosing in context.enclosingDeclarations()) {
                if (enclosing is FirNamedFunction) add(enclosing)
            }
            for (ancestor in findEnclosingElements(context.file, element)) {
                if (ancestor is FirNamedFunction) add(ancestor)
            }
        }
        candidates.any { function ->
            functionMatchers.any { matcher -> matcher.match(function, context.session) }
        }
    }
}
