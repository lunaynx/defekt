package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvFileSource

class FirAnnotationExcluderSpec {

    private val daggerStub = """
        package dagger

        annotation class Component {
            annotation class Factory
        }
    """.trimIndent()

    @ParameterizedTest(name = "Given {0} is excluded when {1} is found then excluder returns {2}")
    @CsvFileSource(resources = ["/annotation_excluder.csv"])
    fun `all csv cases`(exclusion: String, annotation: String, shouldExclude: Boolean) {
        val compiled = FirTestHarness.compile(
            code = """
                package foo

                import dagger.Component
                import dagger.Component.Factory

                $annotation
                fun function() = Unit
            """.trimIndent(),
            additionalFiles = listOf(daggerStub),
        )
        val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
        val excluder = FirAnnotationExcluder(compiled.session, listOf(exclusion.toRegex()))

        assertThat(excluder.shouldExclude(fn)).isEqualTo(shouldExclude)
    }

    @Nested
    inner class SpecialCases {

        @Test
        fun `does not mix annotations with the same simple name from different packages`() {
            val compiled = FirTestHarness.compile(
                """
                    package foo

                    @Deprecated("")
                    fun function() = Unit
                """.trimIndent()
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
            val excluder = FirAnnotationExcluder(compiled.session, listOf("foo\\.Deprecated".toRegex()))

            assertThat(excluder.shouldExclude(fn)).isFalse()
        }

        @Test
        fun `knows where package ends even when package has uppercase segment`() {
            val compiled = FirTestHarness.compile(
                code = """
                    package foo

                    import com.Hello.World

                    @World
                    fun function() = Unit
                """.trimIndent(),
                additionalFiles = listOf(
                    """
                        package com.Hello

                        annotation class World
                    """.trimIndent()
                ),
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
            val excluder = FirAnnotationExcluder(compiled.session, listOf("Hello\\.World".toRegex()))

            assertThat(excluder.shouldExclude(fn)).isFalse()
        }

        @Test
        fun `handles star imports accurately`() {
            val compiled = FirTestHarness.compile(
                code = """
                    package foo

                    import com.hello.*

                    @World
                    fun function() = Unit
                """.trimIndent(),
                additionalFiles = listOf(
                    """
                        package com.hello

                        annotation class World
                    """.trimIndent()
                ),
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()

            assertThat(FirAnnotationExcluder(compiled.session, listOf("foo\\.World".toRegex())).shouldExclude(fn))
                .isFalse()
            assertThat(FirAnnotationExcluder(compiled.session, listOf("com\\.hello\\.World".toRegex())).shouldExclude(fn))
                .isTrue()
        }

        @Test
        fun `matches file-level and enclosing declaration annotations`() {
            val compiled = FirTestHarness.compile(
                code = """
                    @file:MyFileTag

                    package demo

                    @Target(AnnotationTarget.FILE, AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
                    annotation class MyFileTag

                    annotation class ClassTag

                    @ClassTag
                    class Holder {
                        fun member(param: Int) = param
                    }
                """.trimIndent()
            )
            val param = FirTestHarness.collectDescendants<FirValueParameter>(compiled.file).single()
            val holder = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file)
                .single { it.name.asString() == "Holder" }

            val fileExcluder = FirAnnotationExcluder.fromPatterns(compiled.session, listOf("demo.MyFileTag"))
            assertThat(fileExcluder.shouldExclude(param, compiled.file)).isTrue()
            assertThat(fileExcluder.shouldExclude(holder, compiled.file)).isTrue()

            val classExcluder = FirAnnotationExcluder.fromPatterns(compiled.session, listOf("ClassTag"))
            assertThat(classExcluder.shouldExclude(param, compiled.file)).isTrue()
            assertThat(classExcluder.shouldExclude(compiled.file, compiled.file)).isFalse()
        }
    }
}
