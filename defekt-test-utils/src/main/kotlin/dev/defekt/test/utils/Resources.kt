package dev.defekt.test.utils

import java.net.URI
import java.net.URL
import java.nio.file.Path
import kotlin.io.path.toPath

internal object Resources

/**
 * Resolves a classpath resource [name] to a [URL].
 */
fun resourceUrl(name: String): URL {
    val explicitName = if (name.startsWith("/")) name else "/$name"
    return requireNotNull(Resources::class.java.getResource(explicitName)) {
        "Make sure the resource '$name' exists!"
    }
}

/**
 * Resolves a classpath resource [name] to a [URI].
 */
fun resource(name: String): URI = resourceUrl(name).toURI()

/**
 * Resolves a classpath resource [name] to a [Path].
 */
fun resourceAsPath(name: String): Path = resource(name).toPath()

/**
 * Reads the UTF-8 text content of classpath resource [name].
 */
fun readResourceContent(name: String): String = resourceUrl(name).readText()
