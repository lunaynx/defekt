package dev.defekt.generator

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.readText

class GeneratorSpec {

    @Test
    fun `generates default config, deprecation properties, and rule documentation from source dirs`(
        @TempDir tempDir: Path,
    ) {
        val ruleset1 = Path("src/test/resources/ruleset1/src/main/kotlin")
        val ruleset2 = Path("src/test/resources/ruleset2/src/main/kotlin")
        val docsDir = tempDir.resolve("docs")
        val configDir = tempDir.resolve("config")

        val output = ByteArrayOutputStream()
        val args = GeneratorArgs.parse(
            arrayOf(
                "--input",
                "$ruleset1,$ruleset2",
                "--documentation",
                docsDir.toString(),
                "--config",
                configDir.toString(),
                "--config-name",
                "default-defekt-config",
            )
        )

        Generator(
            inputPaths = args.inputPaths,
            documentationPath = args.documentationPath,
            configPath = args.configPath,
            outPrinter = PrintStream(output, true, StandardCharsets.UTF_8),
            configFileName = args.configFileName,
        ).execute()

        val generatedConfig = configDir.resolve("default-defekt-config.yml").readText()
        assertThat(generatedConfig)
            .contains("complexity:")
            .contains("CognitiveComplexMethod:")
            .contains("allowedComplexity: 15")
            .contains("coroutines:")
            .doesNotContain("GlobalCoroutineUsage:")

        val generatedDeprecations = configDir.resolve("deprecation.properties").readText()
        assertThat(generatedDeprecations)
            .contains("coroutines>GlobalCoroutineUsage=Use structured concurrency instead.")

        assertThat(docsDir.resolve("complexity.mdx").readText())
            .contains("CognitiveComplexMethod")
            .contains("allowedComplexity")
        assertThat(docsDir.resolve("coroutines.mdx").readText())
            .contains("GlobalCoroutineUsage")
    }
}
