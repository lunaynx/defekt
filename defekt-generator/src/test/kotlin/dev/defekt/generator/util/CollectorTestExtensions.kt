package dev.defekt.generator.util

import dev.defekt.generator.KotlinFileParser
import dev.defekt.generator.collection.Collector
import org.intellij.lang.annotations.Language

fun <T> Collector<T>.run(@Language("kotlin") code: String): List<T> =
    KotlinFileParser.parseContent(code.trimIndent()) { ktFile ->
        visit(ktFile)
        items
    }
