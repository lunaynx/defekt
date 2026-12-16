package dev.defekt.generator

import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtPsiFactory
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * Parses Kotlin source files into shaded compiler PSI [KtFile] trees using `kotlin-compiler-embeddable`.
 */
object KotlinFileParser {

    /**
     * Parses all `.kt` files under [inputPaths] and invokes [action] with the parsed [KtFile] list,
     * disposing the underlying compiler environment once [action] completes.
     */
    fun <T> parsePaths(inputPaths: List<Path>, action: (List<KtFile>) -> T): T {
        val kotlinFiles = inputPaths
            .flatMap(::collectKotlinFiles)
            .distinct()
            .sortedBy { it.toAbsolutePath().normalize().toString() }

        return withPsiFactory { psiFactory ->
            val ktFiles = kotlinFiles.map { file ->
                psiFactory.createFile(file.name, file.readText(StandardCharsets.UTF_8))
            }
            action(ktFiles)
        }
    }

    /**
     * Parses a single Kotlin source snippet [content] and invokes [action] with the resulting [KtFile].
     */
    fun <T> parseContent(content: String, fileName: String = "Test.kt", action: (KtFile) -> T): T =
        withPsiFactory { psiFactory ->
            action(psiFactory.createFile(fileName, content))
        }

    // standalone PSI parsing via kotlin-compiler-embeddable uses KotlinCoreEnvironment
    @OptIn(CoreEnvironmentDeprecation::class)
    private fun <T> withPsiFactory(action: (KtPsiFactory) -> T): T {
        val disposable = Disposer.newDisposable("defekt-generator-psi")
        try {
            val configuration = CompilerConfiguration.create()
            val environment = KotlinCoreEnvironment.createForProduction(
                projectDisposable = disposable,
                configuration = configuration,
                configFiles = EnvironmentConfigFiles.JVM_CONFIG_FILES,
            )
            val psiFactory = KtPsiFactory(environment.project, markGenerated = false)
            return action(psiFactory)
        } finally {
            Disposer.dispose(disposable)
        }
    }

    private fun collectKotlinFiles(path: Path): List<Path> {
        if (path.isRegularFile()) {
            return if (path.extension == "kt") listOf(path) else emptyList()
        }
        if (!path.isDirectory()) {
            return emptyList()
        }
        return Files.walk(path).use { stream ->
            stream
                .filter { it.isRegularFile() && it.extension == "kt" }
                .toList()
        }
    }
}
