package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Finding
import dev.defekt.test.TestConfig
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.io.path.Path
import kotlin.io.path.readText

private const val ROOT_PACKAGE = "rootPackage"
private const val REQUIRE_ROOT_PACKAGE = "requireRootInDeclaration"

class InvalidPackageDeclarationSpec {

    @Test
    fun `should pass if package declaration is correct`() {
        val findings = InvalidPackageDeclaration(Config.empty)
            .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/foo/bar/correct.kt")

        assertThat(findings).isEmpty()
    }

    @Test
    fun `should report if package declaration does not match source location`() {
        val findings = InvalidPackageDeclaration(Config.empty)
            .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/bar/incorrect.kt")

        val _ = assertThat(findings).singleElement()
            .hasTextLocation(0 to 11)
    }

    @Nested
    inner class `with root package specified` {

        private val config = TestConfig(ROOT_PACKAGE to "com.example")

        @Test
        fun `should pass if file is located within the root package`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/File.kt")

            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass if file is located relative to root package`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/foo/bar/File.kt")

            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass if file is located in directory corresponding to package declaration`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/com/example/foo/bar/File.kt")

            assertThat(findings).isEmpty()
        }

        @Test
        fun `should report if package declaration does not match`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/foo/bar/MismatchedDeclaration.kt")

            assertThat(findings).hasSize(1)
        }

        @Test
        fun `should report if file path matches root package but package declaration differs`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/com/example/File.kt")

            assertThat(findings).hasSize(1)
        }
    }

    @Nested
    inner class `with root package required` {

        private val config = TestConfig(ROOT_PACKAGE to "com.example", REQUIRE_ROOT_PACKAGE to true)

        @Test
        fun `should pass if declaration starts with root package`() {
            val findingsForRelativePath = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/foo/bar/File.kt")

            assertThat(findingsForRelativePath).isEmpty()

            val findingsForFullPath = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/com/example/foo/bar/File.kt")

            assertThat(findingsForFullPath).isEmpty()
        }

        @Test
        fun `should report if root package is missing`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/foo/bar/rootPackageMissing.kt")

            assertThat(findings).hasSize(1)
        }

        @Test
        fun `should report if declaration only shares a prefix with root package`() {
            val findings = InvalidPackageDeclaration(config)
                .lintFile("src/test/resources/InvalidPackageDeclarationSpec/src/com/example_extra/File.kt")

            assertThat(findings).hasSize(1)
        }
    }
}

private fun InvalidPackageDeclaration.lintFile(relativePath: String): List<Finding> {
    val path = Path(relativePath).toAbsolutePath()
    return lint(content = path.readText(), fileName = path.toString())
}
