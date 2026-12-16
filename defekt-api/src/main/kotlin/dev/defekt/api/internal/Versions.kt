package dev.defekt.api.internal

/**
 * Returns the Kotlin compiler version that defekt was compiled against.
 */
fun whichKotlin(): String = BuildConfig.KOTLIN_IMPLEMENTATION_VERSION

/**
 * Returns the bundled defekt version.
 */
fun whichDefekt(): String = BuildConfig.DEFEKT_VERSION
