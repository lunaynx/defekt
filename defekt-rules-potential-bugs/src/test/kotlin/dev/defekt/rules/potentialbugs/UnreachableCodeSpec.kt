package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class UnreachableCodeSpec {
    private val subject = UnreachableCode(Config.empty)

    @Test
    fun `reports unreachable code after return`() {
        val code = """
            fun f(i: Int) {
                if (i == 0) {
                    return
                    println()
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after return in lambda`() {
        val code = """
            fun f(s: String): Boolean {
                s.let {
                    return it.length < 3
                    println()
                }
                return false
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(2)
    }

    @Test
    fun `reports unreachable code after return with label`() {
        val code = """
            fun f(ints: List<Int>): List<Int> {
                return ints.map f@{
                    if (it == 0) {
                        return@f 0
                        println()
                    }
                    return@f 1
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after throwing an exception`() {
        val code = """
            fun f(i: Int) {
                if (i == 0) {
                    throw IllegalArgumentException()
                    println()
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after break and continue`() {
        val code = """
            fun f() {
                for (i in 1..2) {
                    break
                    println()
                }
                for (i in 1..2) {
                    continue
                    println()
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(2)
    }

    @Test
    fun `does not report reachable code after conditional return with label`() {
        val code = """
            fun f(ints: List<Int>) {
                ints.forEach {
                    if (it == 0) return@forEach
                    println()
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report reachable code after if`() {
        val code = """
            fun f(i: Int) {
                if (i == 0) {
                    println()
                }
                throw IllegalArgumentException()
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report reachable code in if body`() {
        val code = """
            fun f(i: Int) {
                if (i == 0) {
                    println(i)
                    throw IllegalArgumentException()
                }
                println()
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `reports unreachable code after if expression`() {
        val code = """
            fun test(b: Boolean): Int {
                if (b) {
                    return 1
                } else {
                    return 2
                }
                return 0
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after when expression`() {
        val code = """
            enum class E { A, B }
            
            fun test(e: E): Int {
                when (e) {
                    E.A -> return 1
                    E.B -> return 2
                }
                return 0
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after try expression`() {
        val code = """
            fun test(): Int {
                try {
                    return 1
                } catch (e: Exception) {
                    throw e
                }
                return 0
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports unreachable code after elvis`() {
        val code = """
            fun test() {
                val a = 2 ?: run {
                    3
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report reachable inline call whose lambda always performs a non-local return`() {
        val code = """
            fun allExhausted(lock: Any, a: Boolean, b: Boolean): Boolean =
                synchronized(lock) {
                    if (a) return false
                    if (b) return true else return false
                }

            fun withElvisRun(map: MutableMap<String, String>, id: String): String {
                val value = map.remove(id) ?: run {
                    println("missing")
                    return ""
                }
                return value
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `still reports unreachable call with lambda after return`() {
        val code = """
            fun invokeLater(block: () -> Unit) = block()

            fun test() {
                return
                invokeLater {
                    println("dead")
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report reachable safe-call let whose lambda always throws`() {
        val code = """
            fun comment(comments: Map<String, String>, position: String) {
                comments[position]?.let {
                    error("Duplicate comment: " + it)
                }
                println(position)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
