package dev.defekt.rules.exceptions

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class NotImplementedDeclarationSpec {
    private val subject = NotImplementedDeclaration(Config.empty)

    @Test
    fun `reports NotImplementedErrors`() {
        val code = """
            fun f() {
                if (1 == 1) throw NotImplementedError()
                throw NotImplementedError()
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(2)
    }

    @Test
    fun `reports TODO method calls`() {
        val code = """
            fun f() {
                TODO("not implemented")
                TODO()
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(2)
    }

    @Test
    fun `does not report TODO comments`() {
        val code = """
            fun f() {
                // TODO
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
