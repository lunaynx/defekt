package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ReplaceSafeCallChainWithRunSpec {

    val subject = ReplaceSafeCallChainWithRun(Config.empty)

    @Test
    fun `reports long chain of unnecessary safe qualified expressions`() {
        val code = """
            val x: String? = "string"
            
            val y = x
                ?.asSequence()
                ?.map { it }
                ?.distinctBy { it }
                ?.iterator()
                ?.forEach(::println)
        """.trimIndent()

        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports short chain of unnecessary safe qualified expressions`() {
        val code = """
            val x: String? = "string"
            
            val y = x
                ?.asSequence()
                ?.map { it }
        """.trimIndent()

        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report a safe call chain which is too short to benefit`() {
        val code = """
            val x: String? = "string"
            
            val y = x
                ?.asSequence()
        """.trimIndent()

        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report a safe call chain on left side of assignment`() {
        val code = """
            class Something {
                var element: Element? = null
            }
            
            class Element(var list: List<String>?)
            
            val z: Something? = Something()
            
            fun modifyList() {
                z?.element?.list = listOf("strings")
            }
        """.trimIndent()

        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `#7849 - does not report a safe call chain on platform type`() {
        val code = """
            fun test() = System.getProperty("propertyName")
                ?.codePoints()
                ?.filter { true }
                ?.map { it }
                ?.allMatch { false }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
