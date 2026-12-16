package dev.defekt.fir.utils.testfixtures

import dev.defekt.api.DefektFileContext
import dev.defekt.api.LightTreeContext
import org.jetbrains.kotlin.KtInMemoryTextSourceFile
import org.jetbrains.kotlin.KtLightSourceElement
import org.jetbrains.kotlin.KtSourceFile
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.VfsBasedProjectEnvironment
import org.jetbrains.kotlin.cli.jvm.config.addJvmClasspathRoots
import org.jetbrains.kotlin.cli.pipeline.jvm.JvmFrontendPipelinePhase
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.JVMConfigurationKeys
import org.jetbrains.kotlin.config.JvmTarget
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.diagnostics.impl.DiagnosticsCollectorImpl
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.context.MutableCheckerContext
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.pipeline.buildFirViaLightTree
import org.jetbrains.kotlin.fir.pipeline.runResolution
import org.jetbrains.kotlin.fir.resolve.SessionHolderImpl
import org.jetbrains.kotlin.fir.resolve.transformers.ReturnTypeCalculatorForFullBodyResolve
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.jvm.environment.JvmClasspath
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.toSourceLinesMapping
import java.io.File
import java.nio.file.Path

/**
 * Result of compiling an in-memory Kotlin source file through the Kotlin 2.5.0 FIR + LightTree frontend.
 */
data class CompiledFirFile(
    val file: FirFile,
    val session: FirSession,
    val lightTree: LightTreeContext,
    val fileContext: DefektFileContext,
)

/**
 * Lightweight in-process Kotlin 2.5.0 FIR + LightTree compiler for unit tests.
 */
object FirTestHarness {

    private val rootDisposable = Disposer.newDisposable("defekt-fir-test-harness")

    private val baseConfiguration: CompilerConfiguration by lazy {
        CompilerConfiguration.create().apply {
            put(CommonConfigurationKeys.MODULE_NAME, "test")
            put(JVMConfigurationKeys.JVM_TARGET, JvmTarget.JVM_17)
            put(JVMConfigurationKeys.JDK_HOME, File(System.getProperty("java.home")))
            addJvmClasspathRoots(resolveClasspathJars())
        }
    }

    private val projectEnvironment: VfsBasedProjectEnvironment by lazy {
        JvmFrontendPipelinePhase.createProjectEnvironment(
            configuration = baseConfiguration,
            parentDisposable = rootDisposable,
            configFiles = EnvironmentConfigFiles.JVM_CONFIG_FILES,
        )
    }

    /**
     * Compiles [code] (and optional [additionalFiles] in the same module) through LightTree + FIR resolution.
     */
    fun compile(
        code: String,
        additionalFiles: List<String> = emptyList(),
        fileName: String = "Test.kt",
        languageVersionSettings: LanguageVersionSettings = LanguageVersionSettingsImpl.DEFAULT,
    ): CompiledFirFile {
        val configuration = baseConfiguration.copy().apply {
            put(CommonConfigurationKeys.LANGUAGE_VERSION_SETTINGS, languageVersionSettings)
        }
        val libraryList = JvmFrontendPipelinePhase.createLibraryListForJvm(
            moduleName = "test",
            configuration = configuration,
            friendPaths = emptyList(),
        )

        val primarySource = KtInMemoryTextSourceFile(fileName, "/$fileName", code)
        val extraSources = additionalFiles.mapIndexed { index, extraCode ->
            val extraName = "Extra$index.kt"
            KtInMemoryTextSourceFile(extraName, "/$extraName", extraCode)
        }
        val allSources: List<KtSourceFile> = listOf(primarySource) + extraSources

        val sessionsWithSources = JvmFrontendPipelinePhase.prepareJvmSessions(
            files = allSources,
            rootModuleName = Name.special("<test>"),
            configuration = configuration,
            projectEnvironment = projectEnvironment,
            librariesClasspath = JvmClasspath.ProjectLibraries(),
            libraryList = libraryList,
            isCommonSource = { false },
            isScript = { false },
            fileBelongsToModule = { _, _ -> true },
            incrementalCompilationContext = null,
        )
        val sessionWithSources = sessionsWithSources.single()
        val session = sessionWithSources.session

        val reporter = DiagnosticsCollectorImpl()
        val rawFiles = session.buildFirViaLightTree(
            files = sessionWithSources.files,
            diagnosticsReporter = reporter,
            useMultiplatformParsing = false,
            reportFilesAndLines = null,
        )
        val (scopeSession, resolvedFiles) = session.runResolution(rawFiles)
        val firFile = resolvedFiles.first()

        val linesMapping = code.toSourceLinesMapping()
        val lightSource = firFile.source as? KtLightSourceElement
            ?: error("Expected KtLightSourceElement on FirFile built via LightTree")
        val lightTree = LightTreeContext(
            treeStructure = lightSource.treeStructure,
            root = lightSource.lighterASTNode,
            sourceText = code,
            linesMapping = linesMapping,
        )
        val checkerContext = MutableCheckerContext(
            sessionHolder = SessionHolderImpl(session, scopeSession),
            returnTypeCalculator = ReturnTypeCalculatorForFullBodyResolve.Default,
        ).enterFile(firFile)

        val fileContext = DefektFileContext(
            file = firFile,
            session = session,
            checkerContext = checkerContext,
            languageVersionSettings = languageVersionSettings,
            sourceFile = primarySource,
            linesMapping = linesMapping,
            path = Path.of(fileName),
            text = code,
            lightTree = lightTree,
        )

        return CompiledFirFile(
            file = firFile,
            session = session,
            lightTree = lightTree,
            fileContext = fileContext,
        )
    }

    /**
     * Collects all descendants of [root] that are instances of [T].
     */
    inline fun <reified T : FirElement> collectDescendants(root: FirElement): List<T> {
        val result = mutableListOf<T>()
        root.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (element is T) {
                        result.add(element)
                    }
                    element.acceptChildren(this)
                }
            }
        )
        return result
    }

    private fun resolveClasspathJars(): List<File> {
        val jars = linkedSetOf<File>()
        val stdlibLocation = Unit::class.java.protectionDomain?.codeSource?.location
        if (stdlibLocation != null) {
            val file = File(stdlibLocation.toURI())
            if (file.exists()) {
                jars.add(file)
            }
        }
        val classpathEntries = System.getProperty("java.class.path").orEmpty().split(File.pathSeparator)
        for (entry in classpathEntries) {
            if (entry.contains("kotlin-stdlib") || entry.contains("kotlinx-coroutines")) {
                val file = File(entry)
                if (file.exists()) {
                    jars.add(file)
                }
            }
        }
        return jars.toList()
    }
}
