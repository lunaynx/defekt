package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class CharArrayToStringCallSpec {
    private val subject = CharArrayToStringCall(Config.empty)

    @Test
    fun `toString() calls`() {
        val code = """
            fun main() {
                val s = ""
                val charArray = "hello".toCharArray()
            
                println("${'$'}s${'$'}charArray")
                println(charArray.toString())
                println(s + charArray)

                println("${'$'}s${'$'}{"hello".toCharArray()}")
                println("hello".toCharArray().toString())
                println(s + "hello".toCharArray())
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).hasSize(6)
    }

    @Test
    fun `not toString() calls`() {
        val code = """
            fun main() {
                val charArray = "hello".toCharArray()
                println(charArray)
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).isEmpty()
    }

    @Test
    fun `concatToString() calls`() {
        val code = """
            fun main() {
                val s = ""
                val charArray = "hello".toCharArray()
            
                println("${'$'}s${'$'}{charArray.concatToString()}")
                println(charArray.concatToString())
                println(s + charArray.concatToString())
            }
        """.trimIndent()
        val actual = subject.lint(code)
        assertThat(actual).isEmpty()
    }
}
