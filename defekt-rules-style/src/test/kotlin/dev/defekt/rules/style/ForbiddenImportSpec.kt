package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.ValueWithReason
import dev.defekt.test.TestConfig
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import dev.defekt.test.toConfig
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.regex.PatternSyntaxException

private const val FORBIDDEN_IMPORTS = "forbiddenImports"
private const val ALLOWED_IMPORTS = "allowedImports"

class ForbiddenImportSpec {
    val code = """
        package foo
        
        import kotlin.jvm.JvmField
        import kotlin.SinceKotlin
        
        import com.example.R.string
        import net.example.R.dimen
        import net.example.R.dimension
        import java.util.*
    """.trimIndent()

    @Test
    fun `should report nothing by default`() {
        val findings = ForbiddenImport(Config.empty).lint(code)
        assertThat(findings).isEmpty()
    }

    @Test
    fun `should report nothing when imports are blank`() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("  "))).lint(code)
        assertThat(findings).isEmpty()
    }

    @Test
    fun `should report nothing when imports do not match`() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("org.*"))).lint(code)
        assertThat(findings).isEmpty()
    }

    @Test
    @DisplayName("should report kotlin.* when imports are kotlin.*")
    fun reportKotlinWildcardImports() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.*"))).lint(code)
        val _ = assertThat(findings)
            .extracting("message")
            .containsExactlyInAnyOrder(
                "The import `kotlin.jvm.JvmField` has been forbidden in the detekt config.",
                "The import `kotlin.SinceKotlin` has been forbidden in the detekt config.",
            )
    }

    @Test
    @DisplayName("should report kotlin.* when imports are kotlin.* with reasons")
    fun reportKotlinWildcardImports2() {
        val config = TestConfig(FORBIDDEN_IMPORTS to listOf(ValueWithReason("kotlin.*", "I'm just joking!").toConfig()))
        val findings = ForbiddenImport(config).lint(code)
        val _ = assertThat(findings).satisfiesExactlyInAnyOrder(
            { val _ = assertThat(it).hasMessage("The import `kotlin.jvm.JvmField` has been forbidden: I'm just joking!") },
            { val _ = assertThat(it).hasMessage("The import `kotlin.SinceKotlin` has been forbidden: I'm just joking!") },
        )
    }

    @Test
    @DisplayName("should report kotlin.SinceKotlin when specified via fully qualified name")
    fun reportKotlinSinceKotlinWhenFqdnSpecified() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotlin"))).lint(code)
        val _ = assertThat(findings).hasSize(1)
    }

    @Test
    @DisplayName("should report kotlin.SinceKotlin and kotlin.jvm.JvmField when specified via fully qualified names")
    fun reportMultipleConfiguredImportsCommaSeparated() {
        val findings =
            ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotlin", "kotlin.jvm.JvmField")))
                .lint(code)
        val _ = assertThat(findings).hasSize(2)
    }

    @Test
    @DisplayName(
        "should report kotlin.SinceKotlin and kotlin.jvm.JvmField when specified via fully qualified names list",
    )
    fun reportMultipleConfiguredImportsInList() {
        val findings =
            ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotlin", "kotlin.jvm.JvmField")))
                .lint(code)
        val _ = assertThat(findings).hasSize(2)
    }

    @Test
    @DisplayName("should report kotlin.SinceKotlin when specified via kotlin.Since*")
    fun reportsKotlinSinceKotlinWhenSpecifiedWithWildcard() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.Since*"))).lint(code)
        val _ = assertThat(findings).hasSize(1)
    }

    @Test
    @DisplayName("should report all of com.example.R.string, net.example.R.dimen, and net.example.R.dimension")
    fun preAndPostWildcard() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("*.R.*"))).lint(code)
        val _ = assertThat(findings).hasSize(3)
    }

    @Test
    @DisplayName("should report net.example.R.dimen but not net.example.R.dimension")
    fun doNotReportSubstringOfFqdn() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("net.example.R.dimen"))).lint(code)
        val _ = assertThat(findings).hasSize(1)
    }

    @Test
    fun `should report import that is not explicitly allowed`() {
        val config = TestConfig(
            FORBIDDEN_IMPORTS to listOf("net.example.*"),
            ALLOWED_IMPORTS to listOf("net.example.R.dimension"),
        )
        val findings = ForbiddenImport(config).lint(code)
        val _ = assertThat(findings).singleElement()
            .hasMessage("The import `net.example.R.dimen` has been forbidden in the detekt config.")
    }

    @Test
    @DisplayName("should match exactly one character for ? in kotlin.SinceKotli?")
    fun singleCharacterWildcardMatchesOneCharacter() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotli?"))).lint(code)
        val _ = assertThat(findings).hasSize(1)
    }

    @Test
    @DisplayName("should not match a missing character for ? in kotlin.SinceKotlin?")
    fun singleCharacterWildcardRequiresACharacter() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotlin?"))).lint(code)
        assertThat(findings).isEmpty()
    }

    @Test
    @DisplayName("should not match anything when a dot is escaped as \\.")
    fun dotsCannotBeEscaped() {
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("""kotlin\.SinceKotlin"""))).lint(code)
        assertThat(findings).isEmpty()
    }

    @Test
    fun `should fail the analysis when a pattern is not valid`() {
        val rule = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.[")))
        val _ = assertThatThrownBy { rule.lint(code) }
            .hasRootCauseInstanceOf(PatternSyntaxException::class.java)
    }

    @Test
    fun `should report an aliased import by its original name`() {
        val aliasedCode = "import kotlin.SinceKotlin as Since"
        val findings = ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("kotlin.SinceKotlin")))
            .lint(aliasedCode)
        val _ = assertThat(findings).hasSize(1)
    }

    @Nested
    inner class `Star imports - 9564` {

        val code = """
            import java.util.*
            import java.util.Date
            import java.util.UUID.*
            import java.util.UUID
        """.trimIndent()

        @Test
        fun `matches all`() {
            val _ = assertThat(
                ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("java.util.*")))
                    .lint(code),
            )
                .hasSize(4)
                .extracting("message")
                .containsExactlyInAnyOrder(
                    "The import `java.util.*` has been forbidden in the detekt config.",
                    "The import `java.util.Date` has been forbidden in the detekt config.",
                    "The import `java.util.UUID.*` has been forbidden in the detekt config.",
                    "The import `java.util.UUID` has been forbidden in the detekt config.",
                )
        }

        @Test
        fun `matches none`() {
            assertThat(
                ForbiddenImport(TestConfig(FORBIDDEN_IMPORTS to listOf("java.util")))
                    .lint(code),
            )
                .isEmpty()
        }
    }
}
