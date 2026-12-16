package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class CollapsibleIfStatementsSpec {
    private val subject = CollapsibleIfStatements(Config.empty)

    @Test
    fun `reports if statements which can be merged`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {}
                    // a comment
                }
            }
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports nested if statements which can be merged`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {
                        if (2 == 2) {}
                    }
                    println()
                }
            }
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report else-if`() {
        val code = """
            fun f() {
                if (true) {}
                else if (1 == 1) {
                    if (true) {}
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report if-else`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {}
                } else {}
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report if-elseif-else`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {}
                } else if (false) {}
                else {}
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report if with statements in the if body`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) ;
                    println()
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report nested if-else`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {
                    } else {}
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report nested if-elseif`() {
        val code = """
            fun f() {
                if (true) {
                    if (1 == 1) {
                    } else if (2 == 2) {}
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
