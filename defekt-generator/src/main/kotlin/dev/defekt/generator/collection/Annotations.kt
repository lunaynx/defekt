package dev.defekt.generator.collection

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import kotlin.reflect.KClass

/**
 * Returns `true` if this element has an annotation matching [annotation].
 */
fun KtAnnotated.isAnnotatedWith(annotation: KClass<out Annotation>): Boolean =
    annotationEntries.any { it.isOfType(annotation) }

/**
 * Returns the first annotation entry matching [annotation], or `null` if absent.
 */
fun KtAnnotated.getAnnotation(annotation: KClass<out Annotation>): KtAnnotationEntry? =
    annotationEntries.firstOrNull { it.isOfType(annotation) }

/**
 * Returns the first parameter string of [annotation], failing if absent.
 */
fun KtAnnotated.firstAnnotationParameter(annotation: KClass<out Annotation>): String =
    checkNotNull(firstAnnotationParameterOrNull(annotation))

/**
 * Returns the first parameter string of [annotation], or `null` if absent.
 */
fun KtAnnotated.firstAnnotationParameterOrNull(annotation: KClass<out Annotation>): String? =
    annotationEntries
        .firstOrNull { it.isOfType(annotation) }
        ?.firstParameterOrNull()

private fun KtAnnotationEntry.isOfType(annotation: KClass<out Annotation>): Boolean =
    shortName?.identifier == annotation.simpleName

private fun KtAnnotationEntry.firstParameterOrNull(): String? =
    valueArguments
        .firstOrNull()
        ?.getArgumentExpression()
        ?.text
        ?.withoutQuotes()

internal fun String.withoutQuotes(): String =
    removeSurrounding(TRIPLE_QUOTES)
        .removeSurrounding(SINGLE_QUOTES)
        .replace(STRING_CONCAT_REGEX, "")

private const val SINGLE_QUOTES = "\""
private const val TRIPLE_QUOTES = "\"\"\""
private val STRING_CONCAT_REGEX = """"\s*\+[\n\s]*"""".toRegex()
