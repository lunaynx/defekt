package dev.defekt.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeBytes

/**
 * Writes the default defekt YAML configuration file to the project directory.
 */
@DisableCachingByDefault(because = "Writes a starter configuration file intended for user customization.")
abstract class DefektGenerateConfigTask : DefaultTask() {

    /**
     * Target path for the generated `defekt.yml` configuration file.
     */
    @get:OutputFile
    abstract val configFile: RegularFileProperty

    /**
     * Writes the default configuration YAML from bundled and classpath resources to [configFile].
     */
    @TaskAction
    fun generateConfig() {
        val targetPath = configFile.get().asFile.toPath()
        val output = ByteArrayOutputStream()

        val classLoader = DefektGenerateConfigTask::class.java.classLoader
        val defaultResource = checkNotNull(
            DefektGenerateConfigTask::class.java.getResourceAsStream(DEFAULT_CONFIG_RESOURCE)
        ) {
            "Bundled resource '$DEFAULT_CONFIG_RESOURCE' was not found on the classpath."
        }
        defaultResource.use { it.copyTo(output) }

        classLoader.getResources(PLUGIN_CONFIG_RESOURCE)
            .asSequence()
            .forEach { url ->
                output.write('\n'.code)
                url.openStream().use { it.copyTo(output) }
            }

        val _ = targetPath.createParentDirectories()
        val content = output.toString(StandardCharsets.UTF_8)
        targetPath.writeBytes(content.toByteArray(StandardCharsets.UTF_8))
        logger.lifecycle("Generated defekt configuration at {}.", targetPath)
    }

    companion object {
        private const val DEFAULT_CONFIG_RESOURCE = "/default-defekt-config.yml"
        private const val PLUGIN_CONFIG_RESOURCE = "config/config.yml"
    }
}
