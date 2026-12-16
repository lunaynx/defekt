package dev.defekt.generator.collection

import org.jetbrains.kotlin.psi.KtFile

/**
 * Collects metadata items of type [T] from parsed Kotlin [KtFile] trees.
 */
interface Collector<out T> {

    /**
     * All items collected so far.
     */
    val items: List<T>

    /**
     * Visits [file] to extract metadata items.
     */
    fun visit(file: KtFile)
}
