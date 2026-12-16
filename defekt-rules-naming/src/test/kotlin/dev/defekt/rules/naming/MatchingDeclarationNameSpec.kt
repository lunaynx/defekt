package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.test.TestConfig
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class MatchingDeclarationNameSpec {

    @Nested
    inner class `compliant test cases` {

        @Test
        fun `should pass for object declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("object O", fileName = "O.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for suppress`() {
            val code = """
                @file:Suppress("MatchingDeclarationName")

                object O
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "Objects.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for class declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("class C", fileName = "C.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for interface declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("interface I", fileName = "I.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for enum declaration`() {
            val code = """
                enum class E {
                    ONE, TWO, THREE
                }
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "E.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for multiple declaration`() {
            val code = """
                class C
                object O
                fun a() = 5
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "MultiDeclarations.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for class declaration with utility functions`() {
            val code = """
                class C
                fun a() = 5
                fun C.b() = 5
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "C.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for class declaration not as first declaration with utility functions`() {
            val code = """
                fun a() = 5
                fun C.b() = 5
                class C
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "Classes.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for private class declaration`() {
            val code = """
                private class C
                fun a() = 5
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "b.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for a class with a typealias`() {
            val code = """
                typealias Foo = FooImpl

                class FooImpl {}
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "Foo.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for class declaration and name with platform suffix`() {
            val findings = MatchingDeclarationName(Config.empty).lint("actual class C", fileName = "C.android.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for class declaration and name with custom platform suffix`() {
            val findings = MatchingDeclarationName(
                TestConfig("multiplatformTargets" to listOf("mySuffix")),
            ).lint("actual class C", fileName = "C.mySuffix.kt")
            assertThat(findings).isEmpty()
        }

        @Test
        fun `should pass for object declaration with suppress on the object`() {
            // compiler-native suppression suppresses findings located inside an annotated declaration
            val findings = MatchingDeclarationName(Config.empty).lint(
                """@Suppress("MatchingDeclarationName") object O""",
                fileName = "Objects.kt",
            )
            assertThat(findings).isEmpty()
        }
    }

    @Nested
    inner class `non-compliant test cases` {

        @Test
        fun `should not pass for object declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("object O", fileName = "Objects.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 8)
        }

        @Test
        fun `should not pass for class declaration with name and unknown suffix`() {
            val findings = MatchingDeclarationName(Config.empty).lint("class C", fileName = "Object.mySuffix.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 7)
        }

        @Test
        fun `should not pass for class declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("class C", fileName = "Classes.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 7)
        }

        @Test
        fun `should not pass for class declaration as first declaration with utility functions`() {
            val code = """
                class C
                fun a() = 5
                fun C.b() = 5
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "ClassUtils.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 7)
        }

        @Test
        fun `should not pass for interface declaration`() {
            val findings = MatchingDeclarationName(Config.empty).lint("interface I", fileName = "Not_I.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 11)
        }

        @Test
        fun `should not pass for enum declaration`() {
            val code = """
                enum class NOT_E {
                    ONE, TWO, THREE
                }
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "E.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 12)
        }

        @Test
        fun `should not pass for a typealias with a different name`() {
            val code = """
                class FooImpl {}
                typealias Bar = FooImpl
            """.trimIndent()
            val findings = MatchingDeclarationName(Config.empty).lint(code, fileName = "Foo.kt")
            assertThat(findings).hasSize(1)
        }

        @Test
        fun `should not pass for class declaration not as first declaration with utility functions when mustBeFirst is false`() {
            val code = """
                fun a() = 5
                fun C.b() = 5
                class C
            """.trimIndent()
            val findings = MatchingDeclarationName(
                TestConfig("mustBeFirst" to false),
            ).lint(code, fileName = "Classes.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(3, 7)
        }

        @Test
        fun `should not pass for class declaration and name with common suffix`() {
            val findings = MatchingDeclarationName(Config.empty).lint("class C", fileName = "C.common.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 7)
        }

        @Test
        fun `should pass for class declaration and name with platform suffix if passed empty platform suffixes`() {
            val findings = MatchingDeclarationName(
                TestConfig("multiplatformTargets" to emptyList<String>()),
            ).lint("actual class C", fileName = "C.jvm.kt")
            val _ = assertThat(findings).singleElement()
                .hasStartSourceLocation(1, 14)
        }
    }

    @Nested
    inner class FileNameWithoutSuffix {

        @Test
        fun `should remove kt suffix`() {
            val filename = "C.kt".fileNameWithoutSuffix()
            assertThat(filename).isEqualTo("C")
        }

        @Test
        fun `should remove kts suffix`() {
            val filename = "C.kts".fileNameWithoutSuffix()
            assertThat(filename).isEqualTo("C")
        }

        @Test
        fun `should not remove non kotlin suffixes`() {
            val filename = "C.java".fileNameWithoutSuffix()
            assertThat(filename).isEqualTo("C.java")
        }

        @Test
        fun `should not remove common suffix`() {
            val filename = "C.common".fileNameWithoutSuffix()
            assertThat(filename).isEqualTo("C.common")
        }

        @Test
        fun `should not remove common_ktx suffix`() {
            val filename = "C.common.ktx".fileNameWithoutSuffix()
            assertThat(filename).isEqualTo("C.common.ktx")
        }
    }
}
