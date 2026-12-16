package dev.defekt.utils

import java.io.InputStream
import java.net.URL

fun URL.openSafeStream(): InputStream =
    openConnection()
        // disable url connection caching to avoid concurrent jar stream issues across invocations
        .apply { useCaches = false }
        .getInputStream()

fun <T> Class<T>.getSafeResourceAsStream(name: String): InputStream? = getResource(name)?.openSafeStream()

fun ClassLoader.getSafeResourceAsStream(name: String): InputStream? = getResource(name)?.openSafeStream()
