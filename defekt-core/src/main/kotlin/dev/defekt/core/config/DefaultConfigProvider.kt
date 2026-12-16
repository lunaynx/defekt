package dev.defekt.core.config

import dev.defekt.utils.getSafeResourceAsStream
import dev.defekt.utils.openSafeStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createParentDirectories

/**
 * Loads the bundled `/default-defekt-config.yml` merged with any plugin `config/config.yml` resources
 * visible on [classLoader].
 */
class DefaultConfigProvider(
    private val classLoader: ClassLoader = DefaultConfigProvider::class.java.classLoader,
) {

    /**
     * Loads and parses the merged default [YamlConfig].
     */
    fun load(): YamlConfig = YamlConfig.load(configInputStream().reader())

    /**
     * Writes the merged default configuration YAML to [targetLocation].
     */
    fun copy(targetLocation: Path) {
        targetLocation.createParentDirectories()
        val _ = Files.copy(configInputStream(), targetLocation, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun configInputStream(): InputStream {
        val outputStream = ByteArrayOutputStream()

        requireNotNull(DefaultConfigProvider::class.java.getSafeResourceAsStream(DEFAULT_CONFIG_RESOURCE)) {
            "Bundled resource '$DEFAULT_CONFIG_RESOURCE' was not found on the classpath."
        }.use { it.copyTo(outputStream) }

        classLoader.getResources(PLUGIN_CONFIG_RESOURCE)
            .asSequence()
            .map { it.openSafeStream() }
            .forEach { inputStream ->
                outputStream.write('\n'.code)
                inputStream.use { it.copyTo(outputStream) }
            }

        return ByteArrayInputStream(outputStream.toByteArray())
    }

    companion object {
        const val DEFAULT_CONFIG_RESOURCE: String = "/default-defekt-config.yml"
        const val PLUGIN_CONFIG_RESOURCE: String = "config/config.yml"
    }
}
