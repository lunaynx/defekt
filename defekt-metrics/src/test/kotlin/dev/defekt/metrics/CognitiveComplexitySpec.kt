package dev.defekt.metrics

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class CognitiveComplexitySpec {

    private fun calculate(code: String): Int {
        val compiled = FirTestHarness.compile(code)
        return CognitiveComplexity.calculate(compiled.file, compiled.lightTree)
    }

    @Test
    fun `sums seven for sumOfPrimes example`() {
        val score = calculate(
            """
                fun sumOfPrimes(max: Int): Int {
                    var total = 0
                    next@ for (i in 1..max) {
                        for (j in 2 until i) {
                            if (i % j == 0) {
                                continue@next
                            }
                        }
                        println(i)
                        total++
                    }
                    return total
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(7)
    }

    @Test
    fun `sums one for getWords example for a single when expression`() {
        val score = calculate(
            """
                fun getWords(number: Int): String = when (number) {
                    1 -> "one"
                    2 -> "a couple"
                    3 -> "a few"
                    else -> "lots"
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(1)
    }

    @Nested
    inner class Recursion {

        @Test
        fun `adds one for recursion inside class`() {
            val score = calculate(
                """
                    class A {
                        fun factorial(n: Int): Int =
                            if (n >= 1) n * this.factorial(n - 1) else 1
                    }
                """.trimIndent()
            )

            assertThat(score).isEqualTo(3)
        }

        @Test
        fun `adds one for top level recursion`() {
            val score = calculate(
                """
                    fun factorial(n: Int): Int =
                        if (n >= 1) n * factorial(n - 1) else 1
                """.trimIndent()
            )

            assertThat(score).isEqualTo(3)
        }

        @Test
        fun `does not add as it is only the same name`() {
            val score = calculate(
                """
                    object O { fun factorial(i: Int): Int = i - 1 }
                    fun factorial(n: Int): Int =
                        if (n >= 1) n * O.factorial(n - 1) else 1
                """.trimIndent()
            )

            assertThat(score).isEqualTo(2)
        }
    }

    @Test
    fun `ignores shorthand operators`() {
        val score = calculate(
            """
                fun parse(args: Array<String>): Nothing = TODO()
                fun main(args: Array<String>) {
                    args.takeIf { it.size > 3 }?.let(::parse) ?: error("not enough arguments")
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(0)
    }

    @Test
    fun `adds one per catch clause`() {
        val score = calculate(
            """
                fun main() {
                    try {
                    } catch (e: IllegalArgumentException) {
                    } catch (e: IllegalStateException) {
                    } catch (e: Throwable) {}
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(3)
    }

    @Test
    fun `adds extra complexity for nesting`() {
        val score = calculate(
            """
                fun main() {
                    try {
                        if (true) {
                            for (i in 0..10) {
                                while (true) {
                                    break
                                }
                            }
                        }
                    } catch (e: Exception) {
                        do {} while (false)
                    }
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(9)
    }

    @Test
    fun `adds nesting for lambdas but not complexity`() {
        assertThat(calculate("fun main() { run { if (true) {} } }")).isEqualTo(2)
    }

    @Test
    fun `adds nesting for nested functions but not complexity`() {
        assertThat(calculate("fun main() { fun run() { if (true) {} } }")).isEqualTo(2)
    }

    @Test
    fun `does not count functions declared inside an object literal`() {
        val score = calculate(
            """
                fun main() = object {
                    fun run() { if (true) {} }
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(0)
    }

    @Test
    fun `does not count functions in an object literal returned from a function`() {
        val score = calculate(
            """
                fun makeRunnable(): Runnable {
                    return object : Runnable {
                        override fun run() { if (true) {} }
                    }
                }
            """.trimIndent()
        )

        assertThat(score).isEqualTo(0)
    }

    @Nested
    inner class BinaryExpressions {

        @Test
        fun `does not increment on just a condition`() {
            assertThat(calculate("fun test(cond: Boolean) = !cond")).isEqualTo(0)
        }

        @Test
        fun `adds one for repeated and operators`() {
            assertThat(calculate("fun test(cond: Boolean) = !cond && !cond")).isEqualTo(1)
            assertThat(calculate("fun test(cond: Boolean) = !cond && !cond && !cond")).isEqualTo(1)
        }

        @Test
        fun `adds one per logical alternate operator`() {
            assertThat(calculate("fun test(cond: Boolean) = !cond && !cond || cond")).isEqualTo(2)
        }

        @Test
        fun `adds one per logical alternate operator with like operators in between`() {
            val score = calculate(
                """
                    fun test(cond: Boolean) {
                        if (
                            !cond
                            && !cond && !cond
                            || cond || cond
                            && cond
                        ) {}
                    }
                """.trimIndent()
            )

            assertThat(score).isEqualTo(4)
        }

        @Test
        fun `adds one for negated similar operator chains`() {
            val single = calculate(
                """
                    fun test(cond: Boolean) {
                        if (
                            !cond
                            && !(cond && cond)
                        ) {}
                    }
                """.trimIndent()
            )
            assertThat(single).isEqualTo(3)

            val triple = calculate(
                """
                    fun test(cond: Boolean) {
                        if (
                            !cond
                            && !(cond && cond && cond)
                        ) {}
                    }
                """.trimIndent()
            )
            assertThat(triple).isEqualTo(3)

            val combined = calculate(
                """
                    fun test(cond: Boolean) {
                        if (
                            !cond
                            && !(cond && cond && cond)
                            || !(cond || cond)
                        ) {}
                    }
                """.trimIndent()
            )
            assertThat(combined).isEqualTo(5)
        }

        @Test
        fun `scores independent boolean chains nested inside lambdas or if sub-expressions`() {
            val nestedInLambda = calculate(
                """
                    fun test(a: Boolean, b: Boolean, c: Boolean): Boolean =
                        a && run { b || c }
                """.trimIndent()
            )
            // outer && (+1) + inner || (+1)
            assertThat(nestedInLambda).isEqualTo(2)

            val nestedInIf = calculate(
                """
                    fun test(a: Boolean, b: Boolean, c: Boolean): Boolean =
                        a && (if (b || c) true else false)
                """.trimIndent()
            )
            // outer && (+1) + if (+1) + inner || (+1) + else (+1)
            assertThat(nestedInIf).isEqualTo(4)
        }
    }

    @Nested
    inner class IfElseExpressions {

        @Test
        fun `counts if-else and else-if chains accurately`() {
            assertThat(
                calculate(
                    """
                        fun test(condition: Boolean) {
                            if (condition) {
                            } else {
                            }
                        }
                    """.trimIndent()
                )
            ).isEqualTo(2)

            assertThat(
                calculate(
                    """
                        fun test(condition: Boolean) {
                            if (condition) {
                            } else if (condition) {
                            } else if (condition) {
                            } else {
                            }
                        }
                    """.trimIndent()
                )
            ).isEqualTo(4)
        }

        @Test
        fun `counts nested else-if chains as thirty nine`() {
            val score = calculate(
                """
                    fun test(condition: Boolean) {
                        if (condition) {
                            if (condition) {
                                while (true) {}
                            } else if (condition) {
                                while (true) {}
                            } else if (condition) {
                                while (true) {}
                            } else {
                                while (true) {}
                            }
                        } else if (condition) {
                            if (condition) {
                                while (true) {}
                            } else if (condition)
                                while (true) {}
                        } else {
                            if (condition) {
                                while (true) {}
                            } else
                                while (true) {}
                        }
                        if (condition) {}
                    }
                """.trimIndent()
            )

            assertThat(score).isEqualTo(39)
        }
    }
}
