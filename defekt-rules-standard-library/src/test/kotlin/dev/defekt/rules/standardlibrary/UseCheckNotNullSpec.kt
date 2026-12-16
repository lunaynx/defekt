package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class UseCheckNotNullSpec {
    val subject = UseCheckNotNull(Config.empty)

    @Test
    fun `reports 'check' calls with a non-null check`() {
        val code = """
            fun test(i: Int?) {
                check(i != null)
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    fun `reports 'check' calls with a non-null check that has 'null' on the left side`() {
        val code = """
            fun test(i: Int?) {
                check(null != i)
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).hasSize(1)
    }

    @Test
    fun `does not report a 'check' call without a non-null check`() {
        val code = """
            fun test(i: Int) {
                check(i > 0)
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).isEmpty()
    }
}
