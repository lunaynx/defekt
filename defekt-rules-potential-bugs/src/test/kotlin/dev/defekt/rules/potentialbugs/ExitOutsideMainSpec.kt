package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class ExitOutsideMainSpec {
    private val subject = ExitOutsideMain(Config.empty)

    @Test
    fun `reports exitProcess used outside main()`() {
        val code = """
            import kotlin.system.exitProcess
            fun f() {
                exitProcess(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports System_exit used outside main()`() {
        val code = """
            fun f() {
                System.exit(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports Runtime_exit used outside main()`() {
        val code = """
            fun f() {
                Runtime.getRuntime().exit(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports Runtime_halt used outside main()`() {
        val code = """
            fun f() {
                Runtime.getRuntime().halt(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report exitProcess used in main()`() {
        val code = """
            import kotlin.system.exitProcess
            fun main() {
                exitProcess(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `does not report System_exit used in main()`() {
        val code = """
            fun main() {
                System.exit(0)
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `reports exitProcess used in nested function in main()`() {
        val code = """
            import kotlin.system.exitProcess
            fun main() {
                fun exit() {
                    exitProcess(0)
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `reports System_exit used in nested function in main()`() {
        val code = """
            fun main() {
                fun exit() {
                    System.exit(0)
                }
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(1)
    }
}
