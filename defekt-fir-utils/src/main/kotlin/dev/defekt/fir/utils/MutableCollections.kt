package dev.defekt.fir.utils

import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Standard Kotlin mutable collection [ClassId]s.
 */
val MUTABLE_COLLECTION_CLASS_IDS: Set<ClassId> = setOf(
    StandardClassIds.MutableIterable,
    StandardClassIds.MutableIterator,
    StandardClassIds.MutableListIterator,
    StandardClassIds.MutableCollection,
    StandardClassIds.MutableList,
    StandardClassIds.MutableSet,
    StandardClassIds.MutableMap,
    StandardClassIds.MutableMapEntry,
)
