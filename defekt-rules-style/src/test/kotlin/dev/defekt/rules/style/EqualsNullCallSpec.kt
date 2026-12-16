package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class EqualsNullCallSpec {
    val subject = EqualsNullCall(Config.empty)

    @Test
    fun `reports equals call with null as parameter`() {
        val code = """
            fun x(a: String) {
                a.equals(null)
            }
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports nested equals call with null as parameter`() {
        val code = """
            fun x(a: String, b: String) {
                a.equals(b.equals(null))
            }
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report equals call with parameter of type string`() {
        val code = """
            fun x(a: String, b: String) {
                a.equals(b)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
