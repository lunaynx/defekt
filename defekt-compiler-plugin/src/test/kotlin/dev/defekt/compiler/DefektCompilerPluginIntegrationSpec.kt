package dev.defekt.compiler

import dev.defekt.api.Rule
import dev.defekt.core.baseline.BaselineFormat
import dev.defekt.core.baseline.DefaultBaseline
import dev.defekt.core.config.YamlConfig
import dev.defekt.core.findings.FindingsStorage
import dev.defekt.test.utils.DefektTestCompiler
import dev.defekt.test.utils.K2JvmCompilationResult
import dev.defekt.utils.PathFilters
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

class DefektCompilerPluginIntegrationSpec {

    private fun pluginClasspaths(): List<String> {
        val entries = linkedSetOf<String>()
        val serviceResource = DefektCompilerPluginRegistrar::class.java.getResource(
            "/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar"
        )
        val mainResourcesRoot = checkNotNull(serviceResource).toURI()
            .let { Path.of(it).parent.parent.parent }
        entries.add(mainResourcesRoot.toAbsolutePath().toString())

        val mainClassesRoot = Path.of(DefektCompilerPluginRegistrar::class.java.protectionDomain.codeSource.location.toURI())
        entries.add(mainClassesRoot.toAbsolutePath().toString())

        val testServiceResource = TestRuleSetProvider::class.java.getResource(
            "/META-INF/services/dev.defekt.api.RuleSetProvider"
        )
        if (testServiceResource != null) {
            val testResourcesRoot = Path.of(testServiceResource.toURI()).parent.parent.parent
            entries.add(testResourcesRoot.toAbsolutePath().toString())
        }
        val testClassesRoot = Path.of(TestRuleSetProvider::class.java.protectionDomain.codeSource.location.toURI())
        entries.add(testClassesRoot.toAbsolutePath().toString())

        return entries.toList()
    }

    private fun writeConfig(dir: Path, yaml: String): String {
        val file = dir.resolve("defekt.yml")
        file.writeText(yaml.trimIndent())
        return file.toAbsolutePath().toString()
    }

    private fun compile(
        workDir: Path,
        sources: Map<String, String>,
        pluginOptions: List<String> = emptyList(),
        extraArgs: List<String> = emptyList(),
        extraPluginClasspaths: List<String> = emptyList(),
    ): K2JvmCompilationResult = DefektTestCompiler.compileWithK2Jvm(
        sources = sources,
        workDir = workDir,
        pluginClasspaths = pluginClasspaths() + extraPluginClasspaths,
        pluginOptions = pluginOptions,
        extraArgs = extraArgs,
    )

    @Test
    fun `emits compiler WARNING by default and succeeds compilation`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Sample.kt" to """
                    fun greet() {
                        println("hello")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:basePath=${tempDir.toAbsolutePath()}",
            ),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.OK)
        assertThat(result.errors).isEmpty()
        assertThat(result.warnings)
            .anySatisfy { warning ->
                assertThat(warning.message).contains("Avoid calling println directly.")
                assertThat(warning.message).contains("[ForbiddenCall]")
                assertThat(warning.location?.line).isEqualTo(2)
            }
    }

    @Test
    fun `fails compilation when rule is promoted to ERROR via defekt yaml`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
                severity: error
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Sample.kt" to """
                    fun greet() {
                        println("hello")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
            ),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.errors)
            .anySatisfy { error ->
                assertThat(error.message).contains("Avoid calling println directly.")
                assertThat(error.message).contains("[ForbiddenCall]")
            }
    }

    @Test
    fun `fails compilation when rule is promoted to ERROR via CLI plugin option`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Sample.kt" to """
                    fun greet() {
                        println("hello")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:error=ForbiddenCall",
            ),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.errors).anySatisfy { error ->
            assertThat(error.message).contains("[ForbiddenCall]")
        }
    }

    @Test
    fun `fails compilation when rule is promoted to ERROR via native -Xwarning-level`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Sample.kt" to """
                    fun greet() {
                        println("hello")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
            ),
            extraArgs = listOf("-Xwarning-level=FORBIDDENCALL:error"),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.errors).anySatisfy { error ->
            assertThat(error.message).contains("[ForbiddenCall]")
        }
    }

    @Test
    fun `supports @Suppress variants and aliases while exempting ForbiddenSuppress`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
                aliases:
                  - LegacyPrintAlias
              ForbiddenSuppress:
                active: true
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Suppressions.kt" to """
                    fun triggerForbiddenSuppress() {}

                    @Suppress("ForbiddenCall")
                    fun suppressedDirect() {
                        println("direct")
                    }

                    @Suppress("defekt.ForbiddenCall")
                    fun suppressedDefektPrefix() {
                        println("defekt")
                    }

                    @Suppress("detekt.ForbiddenCall")
                    fun suppressedDetektPrefix() {
                        println("detekt")
                    }

                    @Suppress("LegacyPrintAlias")
                    fun suppressedAlias() {
                        println("alias")
                    }

                    @Suppress("RuntimePrintAlias")
                    fun suppressedRuntimeAlias() {
                        println("runtime alias")
                    }

                    @Suppress("ForbiddenSuppress")
                    fun cannotSuppressForbiddenSuppress() {
                        triggerForbiddenSuppress()
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:findingsDir=${tempDir.resolve("findings").toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.toAbsolutePath()}",
            ),
        )

        val recorded = FindingsStorage.readAll(tempDir.resolve("findings"))
        assertThat(result.exitCode).isEqualTo(ExitCode.OK)
        assertThat(recorded.map { it.ruleId })
            .describedAs("recorded=%s messages=%s", recorded, result.messages)
            .contains("ForbiddenSuppress")
        assertThat(result.warnings).noneMatch { it.message.contains("[ForbiddenCall]") }
        assertThat(result.warnings)
            .describedAs("warnings=%s messages=%s", result.warnings, result.messages)
            .anySatisfy { warning ->
                assertThat(warning.message).contains("ForbiddenSuppress finding cannot be suppressed.")
                assertThat(warning.message).contains("[ForbiddenSuppress]")
            }
    }

    @Test
    fun `writes findingsDir, suppresses baselined findings, and deletes stale entries when fixed`(
        @TempDir tempDir: Path,
    ) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
              UnsafeNotNull:
                active: true
            """,
        )
        val findingsDir = tempDir.resolve("findings")
        val sourceWithViolations = mapOf(
            "Sample.kt" to """
                fun demo(value: String?): Int {
                    println(value)
                    return value!!.length
                }
            """.trimIndent(),
        )

        // first compile: writes per-file findings JSON
        val firstRun = compile(
            workDir = tempDir.resolve("run1"),
            sources = sourceWithViolations,
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:findingsDir=${findingsDir.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run1").toAbsolutePath()}",
            ),
        )
        assertThat(firstRun.exitCode).isEqualTo(ExitCode.OK)
        assertThat(firstRun.warnings).hasSize(2)

        val firstRecorded = FindingsStorage.readAll(findingsDir)
        assertThat(firstRecorded).hasSize(2)
        assertThat(firstRecorded.all { !it.baselined }).isTrue()

        // create baseline containing only the ForbiddenCall finding
        val forbiddenFinding = firstRecorded.first { it.ruleId == "ForbiddenCall" }
        val baselineFile = tempDir.resolve("baseline.xml")
        BaselineFormat().write(
            baselineFile,
            DefaultBaseline(
                manuallySuppressedIssues = emptySet(),
                currentIssues = setOf(forbiddenFinding.baselineId),
            ),
        )

        // second compile with baseline: ForbiddenCall is suppressed from compiler warnings
        // while still recorded in findingsDir with baselined=true
        val secondRun = compile(
            workDir = tempDir.resolve("run1"),
            sources = sourceWithViolations,
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:baseline=${baselineFile.toAbsolutePath()}",
                "plugin:dev.defekt:findingsDir=${findingsDir.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run1").toAbsolutePath()}",
            ),
        )
        assertThat(secondRun.exitCode).isEqualTo(ExitCode.OK)
        assertThat(secondRun.warnings).noneMatch { it.message.contains("[ForbiddenCall]") }
        assertThat(secondRun.warnings).anyMatch { it.message.contains("[UnsafeNotNull]") }

        val secondRecorded = FindingsStorage.readAll(findingsDir)
        assertThat(secondRecorded).hasSize(2)
        assertThat(secondRecorded.first { it.ruleId == "ForbiddenCall" }.baselined).isTrue()
        assertThat(secondRecorded.first { it.ruleId == "UnsafeNotNull" }.baselined).isFalse()

        // third compile after fixing all findings: stale JSON file in findingsDir is deleted
        val thirdRun = compile(
            workDir = tempDir.resolve("run1"),
            sources = mapOf(
                "Sample.kt" to """
                    fun demo(value: String?): Int = value?.length ?: 0
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:findingsDir=${findingsDir.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run1").toAbsolutePath()}",
            ),
        )
        assertThat(thirdRun.exitCode).isEqualTo(ExitCode.OK)
        assertThat(thirdRun.warnings).isEmpty()
        assertThat(FindingsStorage.readAll(findingsDir)).isEmpty()
        assertThat(findingsDir.listDirectoryEntries("*.json")).isEmpty()
    }

    @Test
    fun `downgrades promoted errors to warnings when ignoreFailures is true while writing findingsDir`(
        @TempDir tempDir: Path,
    ) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
                severity: error
            """,
        )
        val findingsDir = tempDir.resolve("findings")

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Sample.kt" to """
                    fun greet() {
                        println("hello")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:ignoreFailures=true",
                "plugin:dev.defekt:findingsDir=${findingsDir.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.toAbsolutePath()}",
            ),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.OK)
        assertThat(result.errors).isEmpty()
        assertThat(result.warnings).anyMatch { it.message.contains("[ForbiddenCall]") }
        assertThat(FindingsStorage.readAll(findingsDir)).hasSize(1)
    }

    @Test
    fun `suppresses findings via ignoreAnnotated and ignoreFunction config options`(@TempDir tempDir: Path) {
        val configPath = writeConfig(
            tempDir,
            """
            testrules:
              ForbiddenCall:
                active: true
                ignoreAnnotated:
                  - AllowedPrint
                ignoreFunction:
                  - ignoredHelper(kotlin.String)
            """,
        )

        val result = compile(
            workDir = tempDir,
            sources = mapOf(
                "Suppressed.kt" to """
                    annotation class AllowedPrint

                    @AllowedPrint
                    fun annotatedCaller() {
                        println("allowed via annotation")
                    }

                    fun ignoredHelper(msg: String) {
                        println(msg)
                    }

                    fun reportedCaller() {
                        println("must report")
                    }
                """.trimIndent(),
            ),
            pluginOptions = listOf(
                "plugin:dev.defekt:buildUponDefaultConfig=false",
                "plugin:dev.defekt:config=$configPath",
                "plugin:dev.defekt:basePath=${tempDir.toAbsolutePath()}",
            ),
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.OK)
        assertThat(result.errors).isEmpty()
        assertThat(result.warnings)
            .hasSize(1)
            .allSatisfy { warning ->
                assertThat(warning.message).contains("[ForbiddenCall]")
                assertThat(warning.location?.line).isEqualTo(13)
            }
    }

    @Test
    fun `runs built-in rules via ServiceLoader with default config, error promotion, @Suppress, and baseline`(
        @TempDir tempDir: Path,
    ) {
        val sampleSource = mapOf(
            "BuiltinSample.kt" to """
                fun compute(input: String?): Int {
                    val len = input!!.length
                    return len + 42
                }

                fun emptyFn() {}

                @Suppress("UnsafeCallOnNullableType", "MagicNumber")
                fun suppressed(input: String?): Int = input!!.length + 99
            """.trimIndent() + "\n",
        )
        val findingsDir = tempDir.resolve("findings")

        // default compilation with bundled default-defekt-config.yml emits warnings for built-in rules
        val defaultRun = compile(
            workDir = tempDir.resolve("run-default"),
            sources = sampleSource,
            pluginOptions = listOf(
                "plugin:dev.defekt:findingsDir=${findingsDir.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run-default").toAbsolutePath()}",
            ),
        )
        assertThat(defaultRun.exitCode).isEqualTo(ExitCode.OK)
        assertThat(defaultRun.errors).isEmpty()
        assertThat(defaultRun.warnings).anyMatch { it.message.contains("[UnsafeCallOnNullableType]") }
        assertThat(defaultRun.warnings).anyMatch { it.message.contains("[MagicNumber]") }
        assertThat(defaultRun.warnings).anyMatch { it.message.contains("[EmptyFunctionBlock]") }
        // suppressed() should not produce warnings
        assertThat(defaultRun.warnings).noneMatch { it.location?.line == 9 }

        // promoting UnsafeCallOnNullableType via CLI fails compilation with an error
        val errorRun = compile(
            workDir = tempDir.resolve("run-error"),
            sources = sampleSource,
            pluginOptions = listOf(
                "plugin:dev.defekt:error=UnsafeCallOnNullableType",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run-error").toAbsolutePath()}",
            ),
        )
        assertThat(errorRun.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(errorRun.errors).anyMatch { it.message.contains("[UnsafeCallOnNullableType]") }

        // baselining UnsafeCallOnNullableType suppresses the promoted error so compilation succeeds
        val recorded = FindingsStorage.readAll(findingsDir)
        val unsafeFinding = recorded.first { it.ruleId == "UnsafeCallOnNullableType" }
        val baselineFile = tempDir.resolve("baseline.xml")
        BaselineFormat().write(
            baselineFile,
            DefaultBaseline(
                manuallySuppressedIssues = emptySet(),
                currentIssues = setOf(unsafeFinding.baselineId),
            ),
        )
        val baselinedRun = compile(
            workDir = tempDir.resolve("run-baselined"),
            sources = sampleSource,
            pluginOptions = listOf(
                "plugin:dev.defekt:error=UnsafeCallOnNullableType",
                "plugin:dev.defekt:baseline=${baselineFile.toAbsolutePath()}",
                "plugin:dev.defekt:basePath=${tempDir.resolve("run-baselined").toAbsolutePath()}",
            ),
        )
        assertThat(baselinedRun.exitCode).isEqualTo(ExitCode.OK)
        assertThat(baselinedRun.errors).isEmpty()
        assertThat(baselinedRun.warnings).noneMatch { it.message.contains("[UnsafeCallOnNullableType]") }
        assertThat(baselinedRun.warnings).anyMatch { it.message.contains("[EmptyFunctionBlock]") }
    }

    @Test
    fun `discovers custom RuleSetProvider from external jar via ServiceLoader inside kotlinc`(
        @TempDir tempDir: Path,
    ) {
        val customBuildDir = tempDir.resolve("custom-rule-build").createDirectories()
        val apiJar = File(Rule::class.java.protectionDomain.codeSource.location.toURI())
        val compilerJar = File(FirNamedFunction::class.java.protectionDomain.codeSource.location.toURI())
        val customCompile = DefektTestCompiler.compileWithK2Jvm(
            sources = mapOf(
                "CustomRule.kt" to """
                    package external.custom

                    import dev.defekt.api.Config
                    import dev.defekt.api.Rule
                    import dev.defekt.api.RuleName
                    import dev.defekt.api.RuleSet
                    import dev.defekt.api.RuleSetId
                    import dev.defekt.api.RuleSetProvider
                    import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

                    class ExternalCustomRule(config: Config) : Rule(config, "External custom rule.") {
                        override val ruleName: RuleName = RuleName("ExternalCustomRule")

                        override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                            super.visitNamedFunction(namedFunction)
                            if (namedFunction.name.asString() == "forbiddenExternalName") {
                                report(namedFunction, "External custom rule triggered.")
                            }
                        }
                    }

                    class ExternalRuleSetProvider : RuleSetProvider {
                        override val ruleSetId: RuleSetId = RuleSetId("externalcustom")

                        override fun instance(): RuleSet = RuleSet(
                            id = ruleSetId,
                            rules = listOf(::ExternalCustomRule),
                        )
                    }
                """.trimIndent(),
            ),
            workDir = customBuildDir,
            classpath = DefektTestCompiler.defaultClasspathRoots() + listOf(apiJar, compilerJar),
        )
        assertThat(customCompile.exitCode).isEqualTo(ExitCode.OK)

        val customJar = tempDir.resolve("external-custom-rules.jar")
        JarOutputStream(Files.newOutputStream(customJar)).use { jar ->
            Files.walk(customCompile.outputDir).use { stream ->
                stream.filter { it.isRegularFile() }.forEach { classFile ->
                    val entryName = customCompile.outputDir.relativize(classFile).toString().replace('\\', '/')
                    jar.putNextEntry(JarEntry(entryName))
                    jar.write(Files.readAllBytes(classFile))
                    jar.closeEntry()
                }
            }
            jar.putNextEntry(JarEntry("META-INF/services/dev.defekt.api.RuleSetProvider"))
            jar.write("external.custom.ExternalRuleSetProvider\n".toByteArray())
            jar.closeEntry()
        }

        val configPath = writeConfig(
            tempDir,
            """
            externalcustom:
              ExternalCustomRule:
                active: true
            """,
        )

        val appSrc = tempDir.resolve("app/App.kt").apply {
            val _ = parent.createDirectories()
            writeText(
                """
                fun forbiddenExternalName() {}
                """.trimIndent()
            )
        }
        val appClasses = tempDir.resolve("app/classes").createDirectories()

        // launch an isolated kotlinc JVM so defekt-compiler-plugin is loaded exclusively from -Xplugin
        // alongside the external custom rule jar, matching real CLI and Gradle classloader isolation
        val javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val compilerClasspath = buildList {
            add(File(FirNamedFunction::class.java.protectionDomain.codeSource.location.toURI()).absolutePath)
            addAll(DefektTestCompiler.defaultClasspathRoots().map { it.absolutePath })
            runCatching { Class.forName("kotlin.reflect.jvm.internal.KClassImpl") }
                .getOrNull()
                ?.protectionDomain
                ?.codeSource
                ?.location
                ?.toURI()
                ?.let { add(File(it).absolutePath) }
        }.distinct().joinToString(File.pathSeparator)

        val isolatedPluginEntries = buildList {
            val serviceResource = DefektCompilerPluginRegistrar::class.java.getResource(
                "/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar"
            )
            add(Path.of(checkNotNull(serviceResource).toURI()).parent.parent.parent.toAbsolutePath().toString())
            add(File(DefektCompilerPluginRegistrar::class.java.protectionDomain.codeSource.location.toURI()).absolutePath)
            add(File(YamlConfig::class.java.protectionDomain.codeSource.location.toURI()).absolutePath)
            add(File(Rule::class.java.protectionDomain.codeSource.location.toURI()).absolutePath)
            add(File(PathFilters::class.java.protectionDomain.codeSource.location.toURI()).absolutePath)
            add(
                File(
                    Class.forName("dev.defekt.suppressors.SuppressorKt")
                        .protectionDomain.codeSource.location.toURI()
                ).absolutePath
            )
            add(
                File(
                    Class.forName("dev.defekt.fir.utils.FirAnnotationExcluder")
                        .protectionDomain.codeSource.location.toURI()
                ).absolutePath
            )
            val snakeYaml = Class.forName("org.snakeyaml.engine.v2.api.Load")
                .protectionDomain.codeSource.location.toURI()
            add(File(snakeYaml).absolutePath)
            add(customJar.toAbsolutePath().toString())
        }.distinct()

        val command = buildList {
            add(javaBin)
            add("-cp")
            add(compilerClasspath)
            add("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
            add("-d")
            add(appClasses.toAbsolutePath().toString())
            add("-no-stdlib")
            add("-classpath")
            add(DefektTestCompiler.defaultClasspathRoots().joinToString(File.pathSeparator) { it.absolutePath })
            isolatedPluginEntries.forEach { add("-Xplugin=$it") }
            add("-P")
            add("plugin:dev.defekt:config=$configPath")
            add(appSrc.toAbsolutePath().toString())
        }

        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()

        assertThat(exitCode).describedAs("kotlinc output:\n%s", output).isEqualTo(0)
        assertThat(output)
            .containsIgnoringCase("External custom rule triggered.")
            .contains("[ExternalCustomRule]")
    }
}
