package dev.defekt.metrics

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class CyclomaticComplexitySpec {

    private val defaultFunctionComplexity = 1

    @Nested
    inner class BasicFunctionExpressions {

        @Test
        fun `counts elvis operator`() {
            val compiled = FirTestHarness.compile("""fun test() = null as? String ?: "" """)
            assertThat(CyclomaticComplexity.calculate(compiled.file)).isEqualTo(defaultFunctionComplexity + 1)
        }

        @Test
        fun `counts and and or expressions`() {
            val compiled = FirTestHarness.compile("fun test() = if (true || true && false) 1 else 0")
            assertThat(CyclomaticComplexity.calculate(compiled.file)).isEqualTo(defaultFunctionComplexity + 3)
        }

        @Test
        fun `counts while, if, else-if, continue, and break`() {
            val compiled = FirTestHarness.compile(
                """
                    fun test(i: Int) {
                        var j = i
                        while (true) {
                            if (j == 5) {
                                continue
                            } else if (j == 2) {
                                break
                            } else {
                                j += i
                            }
                        }
                        println("finished")
                    }
                """.trimIndent()
            )

            assertThat(CyclomaticComplexity.calculate(compiled.file)).isEqualTo(defaultFunctionComplexity + 5)
        }
    }

    @Nested
    inner class NestingFunctions {

        private val compiled = FirTestHarness.compile(
            """
                fun test(i: Int) {
                    (1..10).forEach { println(it) }
                }
            """.trimIndent()
        )

        @Test
        fun `counts nesting functions by default`() {
            assertThat(CyclomaticComplexity.calculate(compiled.file)).isEqualTo(defaultFunctionComplexity + 1)
        }

        @Test
        fun `ignores nesting functions when configured`() {
            val actual = CyclomaticComplexity.calculate(compiled.file) {
                ignoreNestingFunctions = true
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity)
        }

        @Test
        fun `does not count when nesting function is not in configured set`() {
            val actual = CyclomaticComplexity.calculate(compiled.file) {
                nestingFunctions = emptySet()
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity)
        }

        @Test
        fun `counts when nesting function is in configured set`() {
            val actual = CyclomaticComplexity.calculate(compiled.file) {
                nestingFunctions = setOf("forEach")
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity + 1)
        }
    }

    @Nested
    inner class LocalFunctions {

        private val compiled = FirTestHarness.compile(
            """
                fun test(): String {
                    fun local(flag: Boolean) = if (flag) "a" else "b"
                    return local(true)
                }
            """.trimIndent()
        )

        @Test
        fun `counts local function and its branches by default`() {
            assertThat(CyclomaticComplexity.calculate(compiled.file)).isEqualTo(defaultFunctionComplexity + 2)
        }

        @Test
        fun `counts local function header only when ignoreLocalFunctions is true`() {
            val actual = CyclomaticComplexity.calculate(compiled.file) {
                ignoreLocalFunctions = true
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity + 1)
        }
    }

    @Nested
    inner class WhenExpressions {

        @Test
        fun `counts all when branches when ignoreSimpleWhenEntries is false`() {
            val compiled = FirTestHarness.compile(
                """
                    fun test(x: Long) {
                        when (x) {
                            0L -> {
                                println("zero")
                            }
                            1L -> println("one")
                            else -> println("other")
                        }
                    }
                """.trimIndent()
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()

            val actual = CyclomaticComplexity.calculate(fn) {
                ignoreSimpleWhenEntries = false
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity + 3)
        }

        @Test
        fun `counts simple-only when as one when ignoreSimpleWhenEntries is true`() {
            val compiled = FirTestHarness.compile(
                """
                    fun test(x: Long) {
                        when (x) {
                            0L -> println("zero")
                            1L -> println("one")
                            else -> println("other")
                        }
                    }
                """.trimIndent()
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()

            val actual = CyclomaticComplexity.calculate(fn) {
                ignoreSimpleWhenEntries = true
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity + 1)
        }

        @Test
        fun `counts only block branches when ignoreSimpleWhenEntries is true`() {
            val compiled = FirTestHarness.compile(
                """
                    fun test(x: Long) {
                        when (x) {
                            0L -> {
                                println("zero")
                                println("yay")
                            }
                            1L -> {
                                println("one")
                            }
                            2L -> println("two")
                            else -> println("other")
                        }
                    }
                """.trimIndent()
            )
            val fn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file).single()

            val actual = CyclomaticComplexity.calculate(fn) {
                ignoreSimpleWhenEntries = true
            }
            assertThat(actual).isEqualTo(defaultFunctionComplexity + 2)
        }
    }
}
