package dev.defekt.test.utils

import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.types.isString
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DefektTestCompilerSpec {

    @Test
    fun `resolves Kotlin stdlib types in frontend-only FIR compilation`() {
        val result = DefektTestCompiler.compileFir(
            content = """
                val greeting = listOf("hello").first()
            """.trimIndent(),
        )

        assertThat(result.diagnosticsCollector.hasErrors).isFalse()
        assertThat(result.files).hasSize(1)
        // test inspects top-level declaration parsed directly from snippet
        @OptIn(DirectDeclarationsAccess::class)
        val property = result.files.single().declarations.filterIsInstance<FirProperty>().single()
        assertThat(property.returnTypeRef.coneType.isString).isTrue()
    }

    @Test
    fun `resolves symbols from dependency Kotlin files and Java sources`() {
        val result = DefektTestCompiler.compileFir(
            content = """
                package sample

                fun greet(helper: JavaHelper): String = formatName(helper.name())
            """.trimIndent(),
            dependencies = listOf(
                """
                    package sample

                    fun formatName(value: String): String = "Hello, ${'$'}value"
                """.trimIndent(),
            ),
            javaSources = mapOf(
                "sample/JavaHelper.java" to """
                    package sample;

                    public class JavaHelper {
                        public String name() { return "defekt"; }
                    }
                """.trimIndent(),
            ),
        )

        assertThat(result.diagnosticsCollector.hasErrors).isFalse()
        assertThat(result.files).hasSize(2)
    }

    @Test
    fun `compiles Kotlin source end-to-end with K2JVMCompiler`(@TempDir tempDir: Path) {
        val result = DefektTestCompiler.compileWithK2Jvm(
            sources = mapOf(
                "Main.kt" to """
                    fun answer(): Int = 42
                """.trimIndent(),
            ),
            workDir = tempDir,
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.OK)
        assertThat(result.errors).isEmpty()
    }

    @Test
    fun `reads classpath resources and captures print streams`() {
        assertThat(readResourceContent("cases/DefaultLf.kt")).isNotEmpty()
        assertThat(resourceAsPath("cases/DefaultLf.kt").fileName.toString()).isEqualTo("DefaultLf.kt")

        val stream = StringPrintStream()
        stream.print("defekt")
        assertThat(stream.toString()).isEqualTo("defekt")

        val nullStream = NullPrintStream()
        nullStream.println("ignored")
    }
}
