package dev.defekt.suppressors

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class FunctionSuppressorSpec {

    @Nested
    inner class Factory {

        @Test
        fun `returns null when ignoreFunction is unset or empty`() {
            assertThat(functionSuppressorFactory(buildRule())).isNull()
            assertThat(functionSuppressorFactory(buildRule("ignoreFunction" to emptyList<String>()))).isNull()
        }

        @Test
        fun `returns suppressor when ignoreFunction is non-empty`() {
            assertThat(functionSuppressorFactory(buildRule("ignoreFunction" to listOf("toString")))).isNotNull()
        }
    }

    @Nested
    inner class Suppression {

        @Test
        fun `returns false when finding element is null`() {
            val compiled = FirTestHarness.compile("fun toString() = Unit")
            val suppressor = checkNotNull(functionSuppressorFactory(buildRule("ignoreFunction" to listOf("toString"))))

            assertThat(suppressor.shouldSuppress(buildFinding(null, compiled.fileContext), compiled.fileContext))
                .isFalse()
        }

        @Test
        fun `suppresses matching function, its parameters, and nested local functions`() {
            val compiled = FirTestHarness.compile(
                """
                    package demo

                    class OneClass {
                        fun toString(parameter: String): String {
                            fun hello(name: String) {
                                println("Hello " + name)
                            }
                            hello("World")
                            return ""
                        }

                        fun compare(other: String): String = other
                    }

                    fun toString() = Unit
                """.trimIndent()
            )
            val ctx = compiled.fileContext
            val cls = FirTestHarness.collectDescendants<FirRegularClass>(compiled.file).single()
            val memberToString = FirTestHarness.collectDescendants<FirNamedFunction>(cls)
                .single { it.name.asString() == "toString" }
            val memberParam = memberToString.valueParameters.single()
            val nestedHello = FirTestHarness.collectDescendants<FirNamedFunction>(memberToString)
                .single { it.name.asString() == "hello" }
            val nestedParam = nestedHello.valueParameters.single()
            val compareFn = FirTestHarness.collectDescendants<FirNamedFunction>(cls)
                .single { it.name.asString() == "compare" }
            val topToString = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
                .single { it.name.asString() == "toString" && it !== memberToString }

            val byName = checkNotNull(functionSuppressorFactory(buildRule("ignoreFunction" to listOf("toString"))))
            assertThat(byName.shouldSuppress(buildFinding(compiled.file, ctx), ctx)).isFalse()
            assertThat(byName.shouldSuppress(buildFinding(cls, ctx), ctx)).isFalse()
            assertThat(byName.shouldSuppress(buildFinding(memberToString, ctx), ctx)).isTrue()
            assertThat(byName.shouldSuppress(buildFinding(memberParam, ctx), ctx)).isTrue()
            assertThat(byName.shouldSuppress(buildFinding(nestedHello, ctx), ctx)).isTrue()
            assertThat(byName.shouldSuppress(buildFinding(nestedParam, ctx), ctx)).isTrue()
            assertThat(byName.shouldSuppress(buildFinding(topToString, ctx), ctx)).isTrue()
            assertThat(byName.shouldSuppress(buildFinding(compareFn, ctx), ctx)).isFalse()

            val byNestedName = checkNotNull(functionSuppressorFactory(buildRule("ignoreFunction" to listOf("hello"))))
            assertThat(byNestedName.shouldSuppress(buildFinding(nestedParam, ctx), ctx)).isTrue()
            assertThat(byNestedName.shouldSuppress(buildFinding(memberParam, ctx), ctx)).isFalse()

            val byFqnAndParams = checkNotNull(
                functionSuppressorFactory(buildRule("ignoreFunction" to listOf("demo.OneClass.toString(kotlin.String)")))
            )
            assertThat(byFqnAndParams.shouldSuppress(buildFinding(memberToString, ctx), ctx)).isTrue()
            assertThat(byFqnAndParams.shouldSuppress(buildFinding(topToString, ctx), ctx)).isFalse()
        }
    }
}
