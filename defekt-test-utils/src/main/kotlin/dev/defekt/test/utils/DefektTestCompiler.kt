package dev.defekt.test.utils

import org.jetbrains.kotlin.KtInMemoryTextSourceFile
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.VfsBasedProjectEnvironment
import org.jetbrains.kotlin.cli.jvm.compiler.javaInterop
import org.jetbrains.kotlin.cli.jvm.config.addJavaSourceRoot
import org.jetbrains.kotlin.cli.jvm.config.addJvmClasspathRoots
import org.jetbrains.kotlin.cli.jvm.config.configureJdkClasspathRoots
import org.jetbrains.kotlin.cli.pipeline.jvm.JvmFrontendPipelinePhase
import org.jetbrains.kotlin.com.intellij.openapi.Disposable
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.JVMConfigurationKeys
import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.Services
import org.jetbrains.kotlin.diagnostics.KtDiagnostic
import org.jetbrains.kotlin.diagnostics.impl.DiagnosticsCollectorImpl
import org.jetbrains.kotlin.fir.DependencyListForCliModule
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.FirSourceModuleData
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.pipeline.buildResolveAndCheckFirViaLightTree
import org.jetbrains.kotlin.fir.pipeline.runCheckers
import org.jetbrains.kotlin.fir.session.FirJvmSessionFactory
import org.jetbrains.kotlin.fir.session.KmpModuleKind
import org.jetbrains.kotlin.jvm.environment.JvmClasspath
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.platform.jvm.JvmPlatforms
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

/**
 * Output of a frontend-only K2 FIR compilation via [DefektTestCompiler.compileFir].
 */
class FirCompilationResult(
    val files: List<FirFile>,
    val session: FirSession,
    val diagnosticsCollector: DiagnosticsCollectorImpl,
) {
    /**
     * All diagnostics reported during FIR resolution and checking.
     */
    val diagnostics: List<KtDiagnostic>
        get() = diagnosticsCollector.diagnostics
}

/**
 * Single diagnostic message captured from a [K2JVMCompiler] invocation.
 */
data class CompilerMessage(
    val severity: CompilerMessageSeverity,
    val message: String,
    val location: CompilerMessageSourceLocation?,
)

/**
 * Result of a full [K2JVMCompiler] compilation via [DefektTestCompiler.compileWithK2Jvm].
 */
class K2JvmCompilationResult(
    val exitCode: ExitCode,
    val messages: List<CompilerMessage>,
    val outputDir: Path,
) {
    /**
     * All error and exception messages reported by the compiler.
     */
    val errors: List<CompilerMessage>
        get() = messages.filter { it.severity.isError }

    /**
     * All warning messages reported by the compiler.
     */
    val warnings: List<CompilerMessage>
        get() = messages.filter { it.severity.isWarning }

    /**
     * All info messages reported by the compiler.
     */
    val infos: List<CompilerMessage>
        get() = messages.filter { it.severity == CompilerMessageSeverity.INFO }
}

/**
 * [MessageCollector] that records every compiler diagnostic in memory.
 */
class CollectingMessageCollector : MessageCollector {
    private val collected = mutableListOf<CompilerMessage>()

    /**
     * Snapshot of all messages collected so far.
     */
    val messages: List<CompilerMessage>
        get() = synchronized(collected) { collected.toList() }

    override fun clear() {
        synchronized(collected) { collected.clear() }
    }

    override fun report(
        severity: CompilerMessageSeverity,
        message: String,
        location: CompilerMessageSourceLocation?,
    ) {
        synchronized(collected) {
            val _ = collected.add(CompilerMessage(severity, message, location))
        }
    }

    override fun hasErrors(): Boolean = synchronized(collected) {
        collected.any { it.severity.isError }
    }
}

/**
 * In-process Kotlin 2.5.0 compiler harness for fast FIR-only rule tests and full [K2JVMCompiler] integration tests.
 *
 * The default JDK and standard-library environment and library [FirSession]s are cached once per test JVM,
 * keeping frontend-only snippet compilation to a few milliseconds per test.
 */
object DefektTestCompiler {

    private val defaultFixture: EnvironmentFixture by lazy {
        createFixture(
            disposableName = "DefektTestCompiler-default",
            classpathRoots = defaultClasspathRoots(),
            javaSourceRoot = null,
            registerShutdownHook = true,
        )
    }

    /**
     * Compiles [content] and optional [dependencies] through the Kotlin 2.5.0 LightTree FIR frontend
     * (parse, resolve, and check) without running IR or bytecode generation.
     */
    fun compileFir(
        content: String,
        dependencies: List<String> = emptyList(),
        fileName: String = "Test.kt",
        languageVersionSettings: LanguageVersionSettings = LanguageVersionSettingsImpl.DEFAULT,
        javaSources: Map<String, String> = emptyMap(),
        extensionRegistrars: List<FirExtensionRegistrar> = emptyList(),
        additionalClasspath: List<File> = emptyList(),
    ): FirCompilationResult {
        if (javaSources.isEmpty() && additionalClasspath.isEmpty()) {
            return compileFirWithFixture(
                fixture = defaultFixture,
                content = content,
                dependencies = dependencies,
                fileName = fileName,
                languageVersionSettings = languageVersionSettings,
                extensionRegistrars = extensionRegistrars,
            )
        }

        val tempDir = if (javaSources.isNotEmpty()) {
            Files.createTempDirectory("defekt-test-java-").also { dir ->
                javaSources.forEach { (relativePath, source) ->
                    val target = dir.resolve(relativePath)
                    val _ = target.createParentDirectories()
                    target.writeText(source)
                }
            }
        } else {
            null
        }

        val fixture = createFixture(
            disposableName = "DefektTestCompiler-custom",
            classpathRoots = defaultClasspathRoots() + additionalClasspath,
            javaSourceRoot = tempDir?.toFile(),
            registerShutdownHook = false,
        )
        return try {
            compileFirWithFixture(
                fixture = fixture,
                content = content,
                dependencies = dependencies,
                fileName = fileName,
                languageVersionSettings = languageVersionSettings,
                extensionRegistrars = extensionRegistrars,
            )
        } finally {
            Disposer.dispose(fixture.rootDisposable)
            val _ = tempDir?.toFile()?.deleteRecursively()
        }
    }

    /**
     * Runs a full in-process [K2JVMCompiler] compilation over [sources] in [workDir] with the given
     * compiler [pluginClasspaths], [pluginOptions], and [extraArgs].
     */
    fun compileWithK2Jvm(
        sources: Map<String, String>,
        workDir: Path,
        pluginClasspaths: List<String> = emptyList(),
        pluginOptions: List<String> = emptyList(),
        extraArgs: List<String> = emptyList(),
        classpath: List<File> = defaultClasspathRoots(),
        javaSources: Map<String, String> = emptyMap(),
    ): K2JvmCompilationResult {
        val srcDir = workDir.resolve("src").createDirectories()
        val classesDir = workDir.resolve("classes").createDirectories()

        val kotlinFiles = sources.map { (relativePath, content) ->
            val target = srcDir.resolve(relativePath)
            val _ = target.createParentDirectories()
            target.writeText(content)
            target.toAbsolutePath().toString()
        }

        val javaFiles = if (javaSources.isNotEmpty()) {
            val javaDir = workDir.resolve("java").createDirectories()
            javaSources.map { (relativePath, content) ->
                val target = javaDir.resolve(relativePath)
                val _ = target.createParentDirectories()
                target.writeText(content)
                target.toAbsolutePath().toString()
            }
        } else {
            emptyList()
        }

        val cliArgs = buildList {
            add("-d")
            add(classesDir.toAbsolutePath().toString())
            add("-no-stdlib")
            add("-jvm-target")
            add("17")
            add("-jdk-home")
            add(System.getProperty("java.home"))
            if (classpath.isNotEmpty()) {
                add("-classpath")
                add(classpath.joinToString(File.pathSeparator) { it.absolutePath })
            }
            pluginClasspaths.forEach { pluginPath ->
                add("-Xplugin=$pluginPath")
            }
            pluginOptions.forEach { option ->
                add("-P")
                add(option)
            }
            addAll(extraArgs)
            addAll(kotlinFiles)
            addAll(javaFiles)
        }

        val collector = CollectingMessageCollector()
        val compiler = K2JVMCompiler()
        val arguments = compiler.createArguments()
        compiler.parseArguments(cliArgs.toTypedArray(), arguments)
        val exitCode = compiler.exec(collector, Services.EMPTY, arguments)
        return K2JvmCompilationResult(
            exitCode = exitCode,
            messages = collector.messages,
            outputDir = classesDir,
        )
    }

    /**
     * Returns the default runtime library classpath roots (Kotlin stdlib and optional annotations/coroutines)
     * discovered from the active test JVM classpath.
     */
    fun defaultClasspathRoots(): List<File> {
        val roots = linkedSetOf<File>()
        codeSourceFile(Unit::class.java)?.let(roots::add)
        optionalCodeSourceFile("org.jetbrains.annotations.NotNull")?.let(roots::add)
        optionalCodeSourceFile("kotlinx.coroutines.CoroutineScope")?.let(roots::add)
        optionalCodeSourceFile("kotlinx.coroutines.flow.Flow")?.let(roots::add)
        return roots.toList()
    }

    private fun compileFirWithFixture(
        fixture: EnvironmentFixture,
        content: String,
        dependencies: List<String>,
        fileName: String,
        languageVersionSettings: LanguageVersionSettings,
        extensionRegistrars: List<FirExtensionRegistrar>,
    ): FirCompilationResult {
        val snippetConfig = fixture.baseConfiguration.copy().apply {
            put(CommonConfigurationKeys.LANGUAGE_VERSION_SETTINGS, languageVersionSettings)
        }
        val moduleData = FirSourceModuleData(
            name = Name.special("<defekt-test>"),
            dependencies = fixture.libraryList.regularDependencies,
            dependsOnDependencies = fixture.libraryList.dependsOnDependencies,
            friendDependencies = fixture.libraryList.friendDependencies,
            platform = JvmPlatforms.defaultJvmPlatform,
            isCommon = false,
        )
        val sourceSession = FirJvmSessionFactory.createSourceSession(
            moduleData = moduleData,
            createIncrementalCompilationSymbolProviders = { null },
            extensionRegistrars = extensionRegistrars,
            configuration = snippetConfig,
            context = fixture.sessionContext,
            kmpModuleKind = KmpModuleKind.SingleModule,
            init = {},
        )

        val sourceFiles = buildList {
            add(KtInMemoryTextSourceFile(name = fileName, path = fileName, text = content))
            dependencies.forEachIndexed { index, depContent ->
                val depName = "Dependency$index.kt"
                add(KtInMemoryTextSourceFile(name = depName, path = depName, text = depContent))
            }
        }

        val diagnosticsCollector = DiagnosticsCollectorImpl()
        val output = buildResolveAndCheckFirViaLightTree(
            session = sourceSession,
            ktFiles = sourceFiles,
            diagnosticsReporter = diagnosticsCollector,
            countFilesAndLines = { _, _ -> },
        )
        // buildResolveAndCheckFirViaLightTree only runs Common checkers; run Platform checkers too
        val _ = output.session.runCheckers(
            scopeSession = output.scopeSession,
            firFiles = output.fir,
            diagnosticsCollector = diagnosticsCollector,
            mppCheckerKind = MppCheckerKind.Platform,
        )
        return FirCompilationResult(
            files = output.fir,
            session = output.session,
            diagnosticsCollector = diagnosticsCollector,
        )
    }

    private fun createFixture(
        disposableName: String,
        classpathRoots: List<File>,
        javaSourceRoot: File?,
        registerShutdownHook: Boolean,
    ): EnvironmentFixture {
        val rootDisposable = Disposer.newDisposable(disposableName)
        if (registerShutdownHook) {
            Runtime.getRuntime().addShutdownHook(
                Thread { Disposer.dispose(rootDisposable) }
            )
        }
        val baseConfig = CompilerConfiguration.create().apply {
            put(JVMConfigurationKeys.JDK_HOME, File(System.getProperty("java.home")))
            configureJdkClasspathRoots()
            addJvmClasspathRoots(classpathRoots)
            if (javaSourceRoot != null) {
                addJavaSourceRoot(javaSourceRoot)
            }
            put(CommonConfigurationKeys.LANGUAGE_VERSION_SETTINGS, LanguageVersionSettingsImpl.DEFAULT)
        }
        val projectEnvironment = JvmFrontendPipelinePhase.createProjectEnvironment(
            configuration = baseConfig,
            parentDisposable = rootDisposable,
            configFiles = EnvironmentConfigFiles.JVM_CONFIG_FILES,
        )
        val librariesClasspath = JvmClasspath.ProjectLibraries()
        val sessionContext = FirJvmSessionFactory.Context(
            configuration = baseConfig,
            projectEnvironment = projectEnvironment,
            librariesClasspath = librariesClasspath,
            javaInterop = projectEnvironment.javaInterop(baseConfig),
        )
        val libraryList = JvmFrontendPipelinePhase.createLibraryListForJvm(
            moduleName = "defekt-test",
            configuration = baseConfig,
            friendPaths = emptyList(),
        )
        val sharedLibrarySession = FirJvmSessionFactory.createSharedLibrarySession(
            mainModuleName = Name.special("<defekt-test>"),
            extensionRegistrars = emptyList(),
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT,
            context = sessionContext,
        )
        val librarySession = FirJvmSessionFactory.createLibrarySession(
            sharedLibrarySession = sharedLibrarySession,
            moduleDataProvider = libraryList.moduleDataProvider,
            extensionRegistrars = emptyList(),
            languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT,
            context = sessionContext,
        )
        return EnvironmentFixture(
            rootDisposable = rootDisposable,
            baseConfiguration = baseConfig,
            projectEnvironment = projectEnvironment,
            sessionContext = sessionContext,
            libraryList = libraryList,
            sharedLibrarySession = sharedLibrarySession,
            librarySession = librarySession,
        )
    }

    private fun optionalCodeSourceFile(className: String): File? =
        runCatching { Class.forName(className) }.getOrNull()?.let(::codeSourceFile)

    private fun codeSourceFile(clazz: Class<*>): File? =
        clazz.protectionDomain?.codeSource?.location?.toURI()?.let(::File)?.takeIf { it.exists() }
}

private class EnvironmentFixture(
    val rootDisposable: Disposable,
    val baseConfiguration: CompilerConfiguration,
    @Suppress("unused") // retains VFS project environment for the cached fixture lifetime
    val projectEnvironment: VfsBasedProjectEnvironment,
    val sessionContext: FirJvmSessionFactory.Context,
    val libraryList: DependencyListForCliModule,
    @Suppress("unused") // retains shared library session referenced by librarySession
    val sharedLibrarySession: FirSession,
    @Suppress("unused") // retains resolved library session bound to libraryList moduleData
    val librarySession: FirSession,
)
