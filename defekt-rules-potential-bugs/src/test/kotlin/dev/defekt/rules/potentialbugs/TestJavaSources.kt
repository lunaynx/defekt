package dev.defekt.rules.potentialbugs

import dev.defekt.test.utils.resourceAsPath
import java.nio.file.Files
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.relativeTo

internal fun loadJavaTestSources(subpath: String = "java"): Map<String, String> {
    val root = resourceAsPath(subpath)
    return Files.walk(root).use { stream ->
        stream.filter { it.isRegularFile() && it.toString().endsWith(".java") }
            .toList()
            .associate { file ->
                file.relativeTo(root).toString().replace('\\', '/') to file.readText()
            }
    }
}
