package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class UnsafeCallOnNullableTypeSpec {
    private val subject = UnsafeCallOnNullableType(Config.empty)

    @Test
    fun `reports unsafe call on nullable type`() {
        val code = """
            fun test(str: String?) {
                println(str!!.length)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report unsafe call on platform type`() {
        val code = """
            import java.util.UUID
            
            val version = UUID.randomUUID()!!
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report safe call on nullable type`() {
        val code = """
            fun test(str: String?) {
                println(str?.length)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report safe call in combination with the elvis operator`() {
        val code = """
            fun test(str: String?) {
                println(str?.length ?: 0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
