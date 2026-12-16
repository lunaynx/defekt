package dev.defekt.suppressors

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class AnnotationSuppressorSpec {

    private val composableFiles = listOf(
        """
            package androidx.compose.runtime

            @Target(
                AnnotationTarget.FILE,
                AnnotationTarget.CLASS,
                AnnotationTarget.FUNCTION,
                AnnotationTarget.VALUE_PARAMETER,
            )
            annotation class Composable
        """.trimIndent(),
        """
            package foo.bar

            annotation class Composable
        """.trimIndent(),
        """
            package androidx.compose.ui.tooling.preview

            annotation class Preview(val showBackground: Boolean = true)
        """.trimIndent(),
    )

    @Nested
    inner class Factory {

        @Test
        fun `returns null if ignoreAnnotated is not set or empty`() {
            assertThat(annotationSuppressorFactory(buildRule())).isNull()
            assertThat(annotationSuppressorFactory(buildRule("ignoreAnnotated" to emptyList<String>()))).isNull()
        }

        @Test
        fun `returns suppressor if ignoreAnnotated is non-empty`() {
            assertThat(annotationSuppressorFactory(buildRule("ignoreAnnotated" to listOf("Composable")))).isNotNull()
        }
    }

    @Nested
    inner class Suppression {

        private val suppressor = checkNotNull(
            annotationSuppressorFactory(buildRule("ignoreAnnotated" to listOf("Composable")))
        )

        @Test
        fun `returns false when finding element is null`() {
            val compiled = FirTestHarness.compile("fun foo() = Unit")
            assertThat(suppressor.shouldSuppress(buildFinding(null, compiled.fileContext), compiled.fileContext))
                .isFalse()
        }

        @Test
        fun `suppresses all elements when file has matching file-level annotation`() {
            val compiled = FirTestHarness.compile(
                code = """
                    @file:Composable

                    import androidx.compose.runtime.Composable

                    class OneClass {
                        fun function(parameter: String) {
                            val a = 0
                        }
                    }

                    fun topLevelFunction() = Unit
                """.trimIndent(),
                additionalFiles = composableFiles,
            )
            val ctx = compiled.fileContext
            val cls = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
            val memberFn = FirTestHarness.collectDescendants<FirNamedFunction>(cls).single()
            val param = FirTestHarness.collectDescendants<FirValueParameter>(memberFn).single()
            val topFn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
                .single { it.name.asString() == "topLevelFunction" }

            assertThat(suppressor.shouldSuppress(buildFinding(compiled.file, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(cls, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(memberFn, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(param, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(topFn, ctx), ctx)).isTrue()
        }

        @Test
        fun `suppresses annotated function and its descendants only`() {
            val compiled = FirTestHarness.compile(
                code = """
                    import androidx.compose.runtime.Composable

                    class OneClass {
                        @Composable
                        fun function(parameter: String) {
                            val a = 0
                        }
                    }

                    fun topLevelFunction() = Unit
                """.trimIndent(),
                additionalFiles = composableFiles,
            )
            val ctx = compiled.fileContext
            val cls = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
            val memberFn = FirTestHarness.collectDescendants<FirNamedFunction>(cls).single()
            val param = FirTestHarness.collectDescendants<FirValueParameter>(memberFn).single()
            val topFn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
                .single { it.name.asString() == "topLevelFunction" }

            assertThat(suppressor.shouldSuppress(buildFinding(compiled.file, ctx), ctx)).isFalse()
            assertThat(suppressor.shouldSuppress(buildFinding(cls, ctx), ctx)).isFalse()
            assertThat(suppressor.shouldSuppress(buildFinding(memberFn, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(param, ctx), ctx)).isTrue()
            assertThat(suppressor.shouldSuppress(buildFinding(topFn, ctx), ctx)).isFalse()
        }

        @Test
        fun `matches fqn, globs, import aliases, and annotations with parameters`() {
            val compiled = FirTestHarness.compile(
                code = """
                    package foo.bar

                    import androidx.compose.runtime.Composable as AliasComposable
                    import androidx.compose.ui.tooling.preview.Preview

                    @AliasComposable
                    @Preview(showBackground = true)
                    fun function() = Unit
                """.trimIndent(),
                additionalFiles = composableFiles,
            )
            val ctx = compiled.fileContext
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()
            val finding = buildFinding(fn, ctx)

            fun checkPattern(pattern: String): Boolean =
                checkNotNull(annotationSuppressorFactory(buildRule("ignoreAnnotated" to listOf(pattern))))
                    .shouldSuppress(finding, ctx)

            assertThat(checkPattern("Composable")).isTrue()
            assertThat(checkPattern("androidx.compose.runtime.Composable")).isTrue()
            assertThat(checkPattern("**.Composable")).isTrue()
            assertThat(checkPattern("Compo*")).isTrue()
            assertThat(checkPattern("*.Composable")).isFalse()
            assertThat(checkPattern("foo.bar.Composable")).isFalse()
            assertThat(checkPattern("Preview")).isTrue()
            assertThat(checkPattern("androidx.compose.ui.tooling.preview.Preview")).isTrue()
        }
    }
}
