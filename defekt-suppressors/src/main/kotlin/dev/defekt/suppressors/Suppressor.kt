package dev.defekt.suppressors

import dev.defekt.api.Rule
import dev.defekt.api.Suppressor

/**
 * Builds all configured [Suppressor]s (`ignoreAnnotated` and `ignoreFunction`) for [rule].
 */
fun buildSuppressors(rule: Rule): List<Suppressor> =
    listOfNotNull(
        annotationSuppressorFactory(rule),
        functionSuppressorFactory(rule),
    )
